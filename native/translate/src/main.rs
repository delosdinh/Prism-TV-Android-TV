//! prism-translate: the lyrics translator as a program, for Prism TV's Kodi add-on on CoreELEC (Linux, no Android).
//! The words come in on the standard input and go out on the standard output, a line for each line; nothing is sent
//! anywhere, and no word of a song is ever written to the errors.

use std::collections::HashMap;
use std::io::{Read, Write};
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::{Path, PathBuf};
use std::process::exit;
use std::time::Instant;

use prismtranslate::{languages, load, song_language, translate_with};

const USAGE: &str = "prism-translate --models DIR --from CODE|auto --to CODE [--threads N]   the song on stdin, its translation on stdout
prism-translate --check --models DIR --from CODE --to CODE              only loads the models
prism-translate --detect                                                the language of the song on stdin
prism-translate --version

DIR holds a folder for each model (en-vi-3.0, with its files unzipped). Exit: 0 done, 1 wrong arguments, 2 a model is
missing or can't be read, 3 the translation failed.";

const BAD_ARGUMENTS: i32 = 1;
const NO_MODEL: i32 = 2;
const FAILED: i32 = 3;

#[derive(Default)]
struct Ask {
    models: PathBuf,
    from: String,
    to: String,
    threads: usize,
    check: bool,
    detect: bool,
}

fn stop(code: i32, why: &str) -> ! {
    eprintln!("prism-translate: {why}");
    exit(code)
}

fn read_ask() -> Ask {
    let mut ask = Ask { threads: 2, ..Ask::default() };
    let mut args = std::env::args().skip(1);
    while let Some(a) = args.next() {
        let mut value = || args.next().unwrap_or_else(|| stop(BAD_ARGUMENTS, &format!("{a} needs a value")));
        match a.as_str() {
            "--version" => {
                println!("{}", env!("CARGO_PKG_VERSION"));
                exit(0)
            }
            "--help" | "-h" => {
                println!("{USAGE}");
                exit(0)
            }
            "--models" => ask.models = value().into(),
            "--from" => ask.from = name(&value()),
            "--to" => ask.to = name(&value()),
            "--threads" => ask.threads = value().parse().ok().filter(|n| (1..=8).contains(n)).unwrap_or_else(|| stop(BAD_ARGUMENTS, "--threads takes 1 to 8")),
            "--check" => ask.check = true,
            "--detect" => ask.detect = true,
            _ => stop(BAD_ARGUMENTS, &format!("what is {a}?\n{USAGE}")),
        }
    }
    let complete = !ask.models.as_os_str().is_empty() && !ask.from.is_empty() && !ask.to.is_empty();
    if !ask.detect && (!complete || ask.to == "auto" || (ask.check && ask.from == "auto")) {
        stop(BAD_ARGUMENTS, USAGE);
    }
    ask
}

/// The models' own name for a language: Simplified Chinese is "zh-CN" to most.
fn name(code: &str) -> String {
    match code {
        "zh" | "zh-CN" | "zh-Hans" => "zh-Hans".into(),
        "zh-TW" | "zh-HK" | "zh-Hant" => "zh-Hant".into(),
        c => c.to_string(),
    }
}

/// The folder of the model from one language to another, the newest when there are several.
fn folder(models: &Path, pair: &str) -> Option<PathBuf> {
    let version = |n: &str| -> Option<Vec<u32>> {
        let rest = n.strip_prefix(pair)?;
        if rest.is_empty() {
            return Some(Vec::new());
        }
        Some(rest.strip_prefix('-')?.split(|c: char| !c.is_ascii_digit()).map(|p| p.parse().unwrap_or(0)).collect())
    };
    let found = std::fs::read_dir(models).ok()?.flatten().filter(|e| e.path().join("model").is_file());
    found.filter_map(|e| Some((version(e.file_name().to_str()?).filter(|_| known(pair))?, e.path()))).max().map(|(_, p)| p)
}

/// A pair is two language names and nothing that could lead out of the models' folder.
fn known(pair: &str) -> bool {
    !pair.is_empty() && pair.chars().all(|c| c.is_ascii_alphanumeric() || c == '-')
}

/// The models from one language to another, in order: the one for the two, else through English.
fn way(models: &Path, from: &str, to: &str) -> Option<Vec<PathBuf>> {
    if let Some(one) = folder(models, &format!("{from}-{to}")) {
        return Some(vec![one]);
    }
    if from == "en" || to == "en" {
        return None;
    }
    Some(vec![folder(models, &format!("{from}-en"))?, folder(models, &format!("en-{to}"))?])
}

fn main() {
    let ask = read_ask();
    if ask.check {
        let began = Instant::now();
        let Some(way) = way(&ask.models, &ask.from, &ask.to) else { stop(NO_MODEL, &format!("no model from {} to {}", ask.from, ask.to)) };
        for m in &way {
            if let Err(e) = catch_unwind(AssertUnwindSafe(|| load(m, ask.threads).map(|_| ()))).unwrap_or_else(|_| Err("not a model".into())) {
                stop(NO_MODEL, &format!("{}: {e}", m.display()));
            }
        }
        println!("ok, {} model{} in {} ms", way.len(), if way.len() == 1 { "" } else { "s" }, began.elapsed().as_millis());
        return;
    }

    let mut bytes = Vec::new();
    if std::io::stdin().read_to_end(&mut bytes).is_err() {
        stop(FAILED, "the song can't be read");
    }
    let song: Vec<String> = String::from_utf8_lossy(&bytes).lines().map(String::from).collect();
    if ask.detect {
        println!("{}", song_language(&song));
        return;
    }

    let from = if ask.from == "auto" { song_language(&song).to_string() } else { ask.from.clone() };
    let of_each = languages(&song, &from);
    let mut out = song.clone();
    let worth = |l: &str| l.chars().any(char::is_alphabetic);
    let same = |from: &str| from.is_empty() || from == ask.to || (from.starts_with("zh") && ask.to.starts_with("zh"));
    // every model first: half a song is none
    let mut ways: HashMap<&str, Vec<PathBuf>> = HashMap::new();
    for (l, _) in of_each.iter().zip(&song).filter(|(l, line)| worth(line) && !same(l) && !same(&from)) {
        if ways.contains_key(l.as_str()) {
            continue;
        }
        match way(&ask.models, l, &ask.to) {
            Some(way) => drop(ways.insert(l, way)),
            None if *l == from => stop(NO_MODEL, &format!("no model from {from} to {}", ask.to)),
            // a line in a third language stays as it is
            None => (),
        }
    }
    let mut engines = HashMap::new();
    for m in ways.values().flatten() {
        if !engines.contains_key(m) {
            match catch_unwind(AssertUnwindSafe(|| load(m, ask.threads))).unwrap_or_else(|_| Err("not a model".into())) {
                Ok(e) => engines.insert(m.clone(), e),
                Err(e) => stop(NO_MODEL, &format!("{}: {e}", m.display())),
            };
        }
    }
    for (from, way) in &ways {
        let at: Vec<usize> = (0..song.len()).filter(|&i| of_each[i] == *from && worth(&song[i])).collect();
        let mut words: Vec<String> = at.iter().map(|&i| song[i].clone()).collect();
        for m in way {
            words = catch_unwind(AssertUnwindSafe(|| translate_with(&engines[m], &words, ask.threads))).unwrap_or_else(|_| stop(FAILED, "the model failed"));
        }
        for (i, w) in at.into_iter().zip(words) {
            out[i] = w.replace(['\n', '\r'], " ");
        }
    }
    let mut text = out.join("\n");
    if !out.is_empty() {
        text.push('\n');
    }
    if std::io::stdout().write_all(text.as_bytes()).is_err() {
        exit(FAILED);
    }
}
