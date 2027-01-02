//! Prism TV's lyrics translator, on the box itself (Trung, 29 Dec 2026: "Lyrics translation ... Handy with Vietnamese
//! as your second language"): no account, no key, and the words go nowhere. The models are the ones Firefox translates
//! pages with (Mozilla, MPL-2.0), the engine is Greg Tatum's fxtranslate (MPL-2.0; neon.patch adds the processors TV
//! boxes have). Each model goes to or from English, so the app asks twice for a Korean song in Vietnamese.

use std::collections::{HashMap, HashSet};
use std::path::{Path, PathBuf};

use fxtranslate::engine::Engine;
use whatlang::{Detector, Lang};

/// The languages told apart (whatlang's, of those Firefox has a model for) and the models' names for them. Chinese is
/// told as Simplified or Traditional by its characters ([`chinese`]).
const LANGUAGES: &[(Lang, &str)] = &[
    (Lang::Eng, "en"), (Lang::Vie, "vi"), (Lang::Deu, "de"), (Lang::Spa, "es"), (Lang::Fra, "fr"), (Lang::Ita, "it"),
    (Lang::Por, "pt"), (Lang::Rus, "ru"), (Lang::Cmn, "zh"), (Lang::Jpn, "ja"), (Lang::Kor, "ko"), (Lang::Ara, "ar"),
    (Lang::Aze, "az"), (Lang::Bel, "be"), (Lang::Bul, "bg"), (Lang::Ben, "bn"), (Lang::Cat, "ca"), (Lang::Ces, "cs"),
    (Lang::Dan, "da"), (Lang::Ell, "el"), (Lang::Est, "et"), (Lang::Pes, "fa"), (Lang::Fin, "fi"), (Lang::Guj, "gu"),
    (Lang::Heb, "he"), (Lang::Hin, "hi"), (Lang::Hrv, "hr"), (Lang::Hun, "hu"), (Lang::Ind, "id"), (Lang::Kan, "kn"),
    (Lang::Lit, "lt"), (Lang::Lav, "lv"), (Lang::Mal, "ml"), (Lang::Mar, "mr"), (Lang::Nob, "nb"), (Lang::Nld, "nl"),
    (Lang::Pol, "pl"), (Lang::Ron, "ro"), (Lang::Slk, "sk"), (Lang::Slv, "sl"), (Lang::Srp, "sr"), (Lang::Swe, "sv"),
    (Lang::Tam, "ta"), (Lang::Tel, "te"), (Lang::Tha, "th"), (Lang::Tgl, "tl"), (Lang::Tur, "tr"), (Lang::Ukr, "uk"),
    (Lang::Urd, "ur"),
];

/// Lines translated together on each processor core, and the letters above which a line is taken in sentences.
const TOGETHER: usize = 8;
const LONG: usize = 240;

/// The commonest words of the languages that could be taken for one another.
const WORDS: &str = include_str!("words.txt");

/// Which language `text` is in, by the models' names ("en", "zh-Hans"); "" when it can't be told for certain: a song in
/// the wrong language's model comes out as nonsense, so none is better.
pub fn language(text: &str) -> &'static str {
    let known = LANGUAGES.iter().map(|(l, _)| *l).collect();
    let Some(found) = Detector::with_allowlist(known).detect(text) else { return "" };
    match LANGUAGES.iter().find(|(l, _)| *l == found.lang()) {
        Some((_, "zh")) => chinese(text),
        Some((_, code)) if sure(code, text, found.confidence() > 0.9) => code,
        _ => "",
    }
}

/// The detector always names the likeliest of its languages, so Japanese in Roman letters was Slovenian to it ("Crystal
/// Snow" on both boxes, 2 Jan 2027). A song really in a language is full of that language's commonest words. Where the
/// detector was in two minds (`clear` false) it takes more of them. A language with a script of its own needs no proof.
fn sure(code: &str, text: &str, clear: bool) -> bool {
    match share(code, text) {
        Some(s) => s.telling > 1 && s.among * 100 >= s.all * if clear { s.least } else { s.least * 7 / 5 },
        None => true,
    }
}

/// A song's words held against a language's commonest. A repeated line counts once, and so does "la la la".
#[derive(Debug, PartialEq)]
struct Share {
    among: usize,
    all: usize,
    /// The different ones among them that say something: "no", "te" and "e" are words in half the world.
    telling: usize,
    /// The least share of a song in the language, in a hundred.
    least: usize,
}

/// None for a language with no list.
fn share(code: &str, text: &str) -> Option<Share> {
    let row = WORDS.lines().find_map(|l| l.strip_prefix(code)?.strip_prefix(' '))?;
    let mut row = row.split(' ');
    let least = row.next()?.parse().ok()?;
    let common: HashSet<&str> = row.collect();
    let text = text.to_lowercase();
    let (mut among, mut all) = (0, 0);
    let (mut lines, mut found) = (HashSet::new(), HashSet::new());
    for line in text.lines().filter(|l| lines.insert(*l)) {
        let mut before = "";
        for w in line.split(|c: char| !c.is_alphabetic()).filter(|w| !w.is_empty()) {
            if w != before {
                all += 1;
                if common.contains(w) {
                    among += 1;
                    found.insert(w);
                }
            }
            before = w;
        }
    }
    let telling = found.iter().filter(|w| !(w.len() < 3 && w.is_ascii() && w.ends_with(['a', 'e', 'i', 'o', 'u']))).count();
    Some(Share { among, all, telling, least })
}

/// Whether `text`, the lines in the Latin alphabet of a song in another script, is English, as such lines nearly always
/// are: a few words are taken to be, more must look it (the romaji that some lyrics have under each Japanese line doesn't).
pub fn english(text: &str) -> bool {
    !matches!(share("en", text), Some(s) if s.all >= 12 && s.among * 100 < s.all * 16)
}

/// Traditional or Simplified Chinese, by common characters only one of the two writes.
fn chinese(text: &str) -> &'static str {
    const TRADITIONAL: &str = "這個們說時來對會愛見後開過還沒讓國學長話聽寫車門風飛馬鳥魚紅綠藍聲願淚夢憶歲離難邊點樣";
    const SIMPLIFIED: &str = "这个们说时来对会爱见后开过还没让国学长话听写车门风飞马鸟鱼红绿蓝声愿泪梦忆岁离难边点样";
    let count = |set: &str| text.chars().filter(|c| set.contains(*c)).count();
    if count(TRADITIONAL) > count(SIMPLIFIED) { "zh-Hant" } else { "zh-Hans" }
}

/// The model in the folder `dir` ("model", and "vocab" or "srcvocab" and "trgvocab"), made ready for `threads` cores.
pub fn load(dir: &Path, threads: usize) -> Result<Engine, String> {
    let one = dir.join("vocab");
    let (source, target): (PathBuf, PathBuf) =
        if one.exists() { (one.clone(), one) } else { (dir.join("srcvocab"), dir.join("trgvocab")) };
    Ok(Engine::load_mmapped(dir.join("model"), source, target)?.with_threads(threads.clamp(1, 8)))
}

/// Each of `lines` by the model in `dir`. The model is let go again before this returns.
pub fn translate(dir: &Path, lines: &[String], threads: usize) -> Result<Vec<String>, String> {
    Ok(translate_with(&load(dir, threads)?, lines, threads))
}

/// Each of `lines` by `engine`, one out for each in. A line the model makes nonsense of comes back as it was.
pub fn translate_with(engine: &Engine, lines: &[String], threads: usize) -> Vec<String> {

    // a chorus is translated once
    let mut place: HashMap<&str, usize> = HashMap::new();
    let mut once: Vec<&str> = Vec::new();
    for l in lines {
        let l = l.trim();
        if !l.is_empty() && !place.contains_key(l) {
            place.insert(l, once.len());
            once.push(l);
        }
    }
    let mut said = vec![String::new(); once.len()];
    // lines of one length together: a short one waits for the longest beside it
    let mut order: Vec<usize> = (0..once.len()).collect();
    order.sort_by_key(|&i| once[i].len());
    let (long, short): (Vec<usize>, Vec<usize>) = order.into_iter().partition(|&i| once[i].chars().count() > LONG);
    for some in short.chunks(TOGETHER * threads.clamp(1, 8)) {
        let words: Vec<&str> = some.iter().map(|&i| once[i]).collect();
        for (&i, out) in some.iter().zip(engine.translate_batch(&words)) {
            said[i] = tidy(once[i], &out);
        }
    }
    for i in long {
        said[i] = tidy(once[i], &engine.translate_long(once[i]));
    }
    lines.iter().map(|l| place.get(l.trim()).map(|&i| said[i].clone()).unwrap_or_default()).collect()
}

/// Whether most of a line's letters are the Latin alphabet's (a line with none counts as one).
pub fn latin(line: &str) -> bool {
    let letters = line.chars().filter(|c| c.is_alphabetic());
    let (mut all, mut plain) = (0, 0);
    for c in letters {
        all += 1;
        // Latin and its accents, up to Vietnamese's
        if (c as u32) < 0x250 || (0x1E00..0x1F00).contains(&(c as u32)) {
            plain += 1;
        }
    }
    plain * 2 >= all
}

/// The languages not written in the Latin alphabet.
const OTHER_SCRIPTS: &[&str] = &[
    "ru", "be", "bg", "uk", "sr", "zh-Hans", "zh-Hant", "ja", "ko", "ar", "bn", "el", "fa", "gu", "he", "hi", "kn", "ml", "mr", "ta",
    "te", "th", "ur",
];

/// The lines in the Latin alphabet, or the others, as one text.
fn written(lines: &[String], plain: bool) -> String {
    lines.iter().filter(|l| latin(l) == plain).map(String::as_str).collect::<Vec<_>>().join("\n")
}

/// The language most of a song is in; "" when it can't be told.
pub fn song_language(lines: &[String]) -> &'static str {
    let letters = |s: &str| s.chars().filter(|c| c.is_alphabetic()).count();
    let (plain, other) = (written(lines, true), written(lines, false));
    // a Korean, Japanese or Chinese sign says as much as two or three letters
    language(if letters(&plain) >= letters(&other) * 2 { &plain } else { &other })
}

/// The language of each line of a song in `song`: English lines in a Korean song are English; "" where it can't be told.
pub fn languages(lines: &[String], song: &str) -> Vec<String> {
    let plain = !OTHER_SCRIPTS.contains(&song);
    let aside = if plain {
        language(&written(lines, false))
    } else if english(&written(lines, true)) {
        "en"
    } else {
        ""
    };
    lines.iter().map(|l| if latin(l) == plain { song } else { aside }.to_string()).collect()
}

/// What the model said of `line`, its spelt-out bytes ("<0xE1><0xBB><0x92>", a letter it has no piece for) put
/// together; `line` itself when that is no letter, or when the model ran on far past the line's own length.
fn tidy(line: &str, said: &str) -> String {
    let mut bytes = Vec::with_capacity(said.len());
    let mut rest = said;
    while let Some(at) = rest.find("<0x") {
        let (before, from) = rest.split_at(at);
        bytes.extend_from_slice(before.as_bytes());
        match from.get(3..5).and_then(|h| u8::from_str_radix(h, 16).ok()) {
            Some(b) if from.as_bytes().get(5) == Some(&b'>') => {
                bytes.push(b);
                rest = &from[6..];
            }
            _ => {
                bytes.extend_from_slice(b"<0x");
                rest = &from[3..];
            }
        }
    }
    bytes.extend_from_slice(rest.as_bytes());
    match String::from_utf8(bytes) {
        Ok(s) if !s.trim().is_empty() && s.chars().count() <= line.chars().count() * 5 + 40 => {
            // a full stop the singer's line hasn't
            let s = s.trim();
            let plain = if line.ends_with(['.', '。', '…']) || s.ends_with("..") { s } else { s.trim_end_matches(['.', '。']) };
            if plain.is_empty() { line.to_string() } else { plain.to_string() }
        }
        _ => line.to_string(),
    }
}

/// The app's side: `com.prismtv.player.LyricsNative`.
mod android {
    use jni::objects::{JClass, JObjectArray, JString};
    use jni::sys::{jboolean, jobjectArray, jstring};
    use jni::JNIEnv;
    use std::panic::{catch_unwind, AssertUnwindSafe};

    /// Two of a TV box's four cores: the page goes on moving and the music goes on playing.
    const CORES: usize = 2;

    #[no_mangle]
    pub extern "system" fn Java_com_prismtv_player_LyricsNative_language(mut env: JNIEnv, _class: JClass, text: JString) -> jstring {
        let Ok(text) = env.get_string(&text).map(String::from) else { return std::ptr::null_mut() };
        let code = catch_unwind(|| super::language(&text)).unwrap_or("");
        env.new_string(code).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
    }

    #[no_mangle]
    pub extern "system" fn Java_com_prismtv_player_LyricsNative_english(mut env: JNIEnv, _class: JClass, text: JString) -> jboolean {
        let Ok(text) = env.get_string(&text).map(String::from) else { return 0 };
        catch_unwind(|| super::english(&text)).unwrap_or(false) as jboolean
    }

    /// The lines translated by the model in the folder `dir`; null when that failed.
    #[no_mangle]
    pub extern "system" fn Java_com_prismtv_player_LyricsNative_translate(
        mut env: JNIEnv,
        _class: JClass,
        dir: JString,
        lines: JObjectArray,
    ) -> jobjectArray {
        run(&mut env, &dir, &lines).unwrap_or(std::ptr::null_mut())
    }

    fn run(env: &mut JNIEnv, dir: &JString, lines: &JObjectArray) -> Option<jobjectArray> {
        let dir: String = env.get_string(dir).ok()?.into();
        let n = env.get_array_length(lines).ok()?;
        let mut words = Vec::with_capacity(n as usize);
        for i in 0..n {
            // each reference let go at once: a song has more lines than Android 7 has room for
            let line = JString::from(env.get_object_array_element(lines, i).ok()?);
            words.push(String::from(env.get_string(&line).ok()?));
            env.delete_local_ref(line).ok()?;
        }
        let said = catch_unwind(AssertUnwindSafe(|| super::translate(dir.as_ref(), &words, CORES))).ok()?.ok()?;
        let empty = env.new_string("").ok()?;
        let out = env.new_object_array(n, "java/lang/String", &empty).ok()?;
        for (i, s) in said.iter().enumerate() {
            let s = env.new_string(s).ok()?;
            env.set_object_array_element(&out, i as i32, &s).ok()?;
            env.delete_local_ref(s).ok()?;
        }
        Some(out.into_raw())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn told_apart() {
        assert_eq!("en", language("Baby, don't let go of my hand tonight, we drive until the morning light"));
        assert_eq!("vi", language("Em yêu, đừng buông tay anh ra tối nay, chúng ta lái xe đến sáng"));
        assert_eq!("es", language("No sueltes mi mano esta noche, conducimos hasta la mañana y la radio sigue sonando"));
        assert_eq!("de", language("Lass meine Hand heute Nacht nicht los, wir fahren bis zum Morgen und das Radio spielt weiter"));
        assert_eq!("fr", language("Ne lâche pas ma main ce soir, nous roulons jusqu'au matin et la radio joue encore"));
        assert_eq!("it", language("Non lasciare la mia mano stanotte, guidiamo fino al mattino e la radio suona ancora"));
        assert_eq!("pt", language("Não solte a minha mão esta noite, dirigimos até de manhã e o rádio continua tocando"));
        assert_eq!("ru", language("Не отпускай мою руку этой ночью, мы едем до утра"));
        assert_eq!("ko", language("오늘 밤 내 손을 놓지 마, 우리는 아침까지 달려"));
        assert_eq!("ja", language("今夜は私の手を離さないで、朝まで走ろう"));
        assert_eq!("zh-Hans", language("今晚不要放开我的手，我们开车到天亮"));
        assert_eq!("zh-Hant", language("今晚不要放開我的手，我們開車到天亮"));
        assert_eq!("", language("♪ 1234"));
        assert_eq!("sl", language("Nocoj ne spusti moje roke, voziva se do jutra in radio še vedno igra zame in zate"));
        assert_eq!("hr", language("Večeras ne puštaj moju ruku, vozimo se do jutra i radio još uvijek svira za nas"));
        assert_eq!("tl", language("Huwag mong bitawan ang kamay ko ngayong gabi, magmamaneho tayo hanggang umaga"));
        assert_eq!("id", language("Jangan lepaskan tanganku malam ini, kita akan pergi sampai pagi dan radio masih bernyanyi"));
        assert_eq!("tr", language("Bu gece elimi bırakma, sabaha kadar gidiyoruz ve radyo hâlâ bizim için çalıyor"));
        assert_eq!("fi", language("Älä päästä kädestäni irti tänä yönä, sillä minä haluan olla sinun kanssasi aamuun asti, kun radio vielä soittaa"));
    }

    /// Words the detector has to give some language's name to: none is better than a wrong one.
    #[test]
    fn not_certain() {
        // Japanese and Korean in Roman letters, Hindi too
        assert_eq!("", language("Konya wa watashi no te wo hanasanaide\nAsa made hashirou\nRajio wa mada utatte iru\nKimi to futari de umi no hou e"));
        assert_eq!("", language("oneul bam nae soneul nohji ma\nurineun achimkkaji dallyeo\nradioneun gyesok noraehago\nneowa na duriseo badaro"));
        assert_eq!("", language("Aaj raat mera haath mat chhodo\nHum subah tak chalenge\nRadio ab bhi gaa raha hai\nTum aur main samundar ki or"));
        // Kazakh isn't Russian, nor Basque Indonesian
        assert_eq!("", language("Бүгін түнде қолымды жіберме\nБіз таңға дейін жүреміз\nРадио әлі ән айтып тұр"));
        assert_eq!("", language("Ez askatu nire eskua gaur gauean\nGoizera arte gidatuko dugu\nIrratiak oraindik abesten du"));
        assert_eq!("", language("Oh oh oh\nLa la la\nOoh"));
    }

    #[test]
    fn the_words_listed() {
        let listed: Vec<Vec<&str>> = WORDS.lines().filter(|l| !l.starts_with('#')).map(|l| l.split(' ').collect()).collect();
        assert_eq!(32, listed.len());
        for row in listed {
            assert!(LANGUAGES.iter().any(|(_, code)| *code == row[0]), "{}", row[0]);
            assert!((5..=25).contains(&row[1].parse::<u32>().unwrap()), "{}", row[0]);
            assert!(row.len() >= 60 && row[2..].iter().all(|w| w.chars().all(char::is_alphabetic)), "{}", row[0]);
        }
        // a repeated line counts once, and so does a word sung over and over
        assert_eq!(Some(Share { among: 3, all: 5, telling: 2, least: 25 }), share("en", "You and me, baby\nLa la la\nyou and me, baby"));
        assert_eq!(None, share("ja", "今夜"));
    }

    /// Lyrics with romaji under each line of Japanese: that isn't English.
    #[test]
    fn romaji_under_japanese() {
        let song = ["今夜は私の手を離さないで", "Konya wa watashi no te wo hanasanaide", "朝まで二人で海の方へ走ろう", "Asa made futari de umi no hou e hashirou"].map(String::from);
        assert_eq!("ja", languages(&song, "ja")[0]);
        assert_eq!("", languages(&song, "ja")[1]);
        assert!(english("Baby, hold on") && english("Oh my my my") && english(""));
    }

    #[test]
    fn spelt_out_bytes() {
        assert_eq!("Ồ, oh, oh", tidy("Oh, oh, oh", "<0xE1><0xBB><0x92>, oh, oh"));
        // half a letter is none, and neither is a line run on for ever
        assert_eq!("Oh", tidy("Oh", "<0xE1><0xBB>, oh"));
        assert_eq!("Na", tidy("Na", &"na ".repeat(60)));
        assert_eq!("Na", tidy("Na", " "));
        assert_eq!("a <0xZZ> b <0x", tidy("a b", "a <0xZZ> b <0x"));
        // no full stop of the model's own
        assert_eq!("The radio plays on", tidy("라디오는 계속 노래하고", "The radio plays on."));
        assert_eq!("It rained.", tidy("비가 왔다.", "It rained."));
        assert_eq!("And then...", tidy("그리고", "And then..."));
    }

    #[test]
    fn english_lines_in_a_korean_song() {
        let song = ["오늘 밤 내 손을 놓지 마", "Baby hold on", "", "우리는 아침까지 달려"].map(String::from);
        assert_eq!("ko", song_language(&song));
        assert_eq!(["ko", "en", "en", "ko"].map(String::from).to_vec(), languages(&song, "ko"));
        let song = ["Em yêu, đừng buông tay anh ra tối nay", "Chúng ta lái xe đến sáng", "Ồ"].map(String::from);
        assert_eq!("vi", song_language(&song));
        assert_eq!(["fr", "fr", "fr"].map(String::from).to_vec(), languages(&song, "fr"));
        assert!(latin("Mỗi con đường") && latin("♪") && !latin("Не отпускай"));
    }

    #[test]
    fn no_model() {
        assert!(translate(Path::new("/nowhere"), &["Hello".to_string()], 1).is_err());
    }

    /// For real, when PRISM_MODEL names a folder with an English to Vietnamese model (CI fetches one).
    #[test]
    fn for_real() {
        let Some(dir) = std::env::var_os("PRISM_MODEL") else { return };
        let lines: Vec<String> = ["We drive until the morning", "", "Hold on a little longer", "We drive until the morning"].map(String::from).to_vec();
        let said = translate(Path::new(&dir), &lines, 1).unwrap();
        assert_eq!(said, translate(Path::new(&dir), &lines, 3).unwrap());
        assert_eq!(4, said.len());
        assert_eq!("vi", language(&said.join(". ")));
        assert_eq!("", said[1]);
        assert_eq!(said[0], said[3]);
        println!("{said:?}");
    }
}
