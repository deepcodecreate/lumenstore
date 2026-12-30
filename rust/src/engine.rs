use rayon::prelude::*;
use unicode_normalization::{char::is_combining_mark, UnicodeNormalization};

const FA_KEYS: &str = "ضصثقفغعهخحجچشسیبلاتنمکگظطزرذدپو";
const EN_KEYS: &str = "qwertyuiop[]asdfghjkl;'zxcvbnm,";
const MAX_RESULTS: usize = 250;

type Word = Vec<char>;

pub struct Doc {
    order: String,
    name: String,
    name_chars: Word,
    pkg: String,
    summary: String,
    categories: String,
    name_tokens: Vec<Word>,
    pkg_tokens: Vec<Word>,
    summary_tokens: Vec<Word>,
}

impl Doc {
    pub fn new(name: &str, pkg: &str, summary: &str, categories: &str) -> Doc {
        let n = normalize(name);
        let mut cats = String::new();
        for c in categories.split('\n').filter(|c| !c.is_empty()) {
            cats.push_str(&normalize(c));
            cats.push(' ');
        }
        Doc {
            order: name.to_lowercase(),
            name_chars: n.chars().collect(),
            name: n,
            pkg: normalize(pkg),
            summary: normalize(summary),
            categories: cats,
            name_tokens: tokens(name),
            pkg_tokens: tokens(pkg),
            summary_tokens: tokens(summary),
        }
    }
}

struct Query {
    text: String,
    chars: Word,
}

fn unify(c: char) -> char {
    match c {
        'ي' | 'ى' => 'ی',
        'ك' => 'ک',
        'ة' | 'ۀ' => 'ه',
        'ؤ' => 'و',
        'أ' | 'إ' | 'آ' => 'ا',
        _ => c,
    }
}

fn normalize_chars(raw: &str) -> impl Iterator<Item = char> + '_ {
    raw.chars()
        .flat_map(char::to_lowercase)
        .nfd()
        .filter(|c| !is_combining_mark(*c))
        .map(|c| match unify(c) {
            d @ '۰'..='۹' => char::from(b'0' + (d as u32 - '۰' as u32) as u8),
            d @ '٠'..='٩' => char::from(b'0' + (d as u32 - '٠' as u32) as u8),
            other => other,
        })
}

fn normalize(raw: &str) -> String {
    normalize_chars(raw).filter(|c| c.is_alphanumeric()).collect()
}

fn tokens(raw: &str) -> Vec<Word> {
    let mut spaced = String::with_capacity(raw.len());
    let mut prev = ' ';
    for c in raw.chars() {
        if c.is_ascii_uppercase() && (prev.is_ascii_lowercase() || prev.is_ascii_digit()) {
            spaced.push(' ');
        }
        spaced.push(c);
        prev = c;
    }
    let chars: Word = normalize_chars(&spaced).collect();
    chars
        .split(|c| !c.is_alphanumeric())
        .filter(|w| !w.is_empty())
        .map(|w| w.to_vec())
        .collect()
}

fn map_persian_layout(raw: &str) -> Option<String> {
    let mut any = false;
    let mapped = raw
        .chars()
        .flat_map(char::to_lowercase)
        .map(unify)
        .map(|c| match FA_KEYS.chars().position(|k| k == c) {
            Some(i) => {
                any = true;
                EN_KEYS.chars().nth(i).unwrap_or(c)
            }
            None => c,
        })
        .collect();
    any.then_some(mapped)
}

fn variants(raw: &str) -> Vec<Query> {
    let primary = normalize(raw);
    if primary.is_empty() {
        return Vec::new();
    }
    let mut list = vec![primary];
    if let Some(m) = map_persian_layout(raw).map(|m| normalize(&m)) {
        if !m.is_empty() && !list.contains(&m) {
            list.push(m);
        }
    }
    list.into_iter()
        .map(|text| Query { chars: text.chars().collect(), text })
        .collect()
}

fn allowed_errors(len: usize, slack: usize) -> usize {
    if len <= 2 {
        return 0;
    }
    let base = match len {
        0..=3 => 0,
        4..=5 => 1,
        6..=8 => 2,
        _ => 3,
    };
    (base + slack).min((len / 2).max(1))
}

fn approx_substring(p: &[char], t: &[char], max_err: usize) -> usize {
    let (m, n) = (p.len(), t.len());
    if m == 0 {
        return 0;
    }
    if n == 0 {
        return m;
    }
    let mut prev2 = vec![0usize; n + 1];
    let mut prev = vec![0usize; n + 1];
    let mut cur = vec![0usize; n + 1];
    for i in 1..=m {
        cur[0] = i;
        let pc = p[i - 1];
        let mut row_min = i;
        for j in 1..=n {
            let cost = usize::from(pc != t[j - 1]);
            let mut v = (prev[j] + 1).min(cur[j - 1] + 1).min(prev[j - 1] + cost);
            if i > 1 && j > 1 && pc == t[j - 2] && p[i - 2] == t[j - 1] {
                v = v.min(prev2[j - 2] + 1);
            }
            cur[j] = v;
            row_min = row_min.min(v);
        }
        if row_min > max_err + (m - i) {
            return max_err + 1;
        }
        std::mem::swap(&mut prev2, &mut prev);
        std::mem::swap(&mut prev, &mut cur);
    }
    prev.iter().copied().min().unwrap_or(m).min(m)
}

fn subsequence_gaps(p: &[char], t: &[char]) -> Option<usize> {
    let mut ti = 0;
    let mut first = None;
    let mut last = 0;
    for &c in p {
        while ti < t.len() && t[ti] != c {
            ti += 1;
        }
        if ti >= t.len() {
            return None;
        }
        first.get_or_insert(ti);
        last = ti;
        ti += 1;
    }
    first.map(|f| last - f + 1 - p.len())
}

fn token_score(d: &Doc, q: &[char], slack: usize) -> i32 {
    let mut best = 0;
    for t in &d.name_tokens {
        if t.as_slice() == q {
            best = best.max(880);
        } else if t.starts_with(q) {
            best = best.max(800);
        }
    }
    if d.pkg_tokens.iter().any(|t| t.as_slice() == q) {
        best = best.max(520);
    }
    let allowed = allowed_errors(q.len(), slack);
    if allowed == 0 {
        return best;
    }
    for t in d.name_tokens.iter().filter(|t| t.len() >= 3) {
        let dist = approx_substring(q, t, allowed);
        if dist <= allowed {
            best = best.max(660 - 80 * dist as i32);
        }
    }
    if q.len() >= 4 && best < 280 {
        for t in d.summary_tokens.iter().filter(|t| t.len() >= 4) {
            if t.as_slice() == q {
                best = best.max(280);
            } else if approx_substring(q, t, allowed) <= allowed.min(1) {
                best = best.max(200);
            }
        }
    }
    best
}

fn score_doc(d: &Doc, q: &Query, slack: usize) -> i32 {
    if d.name == q.text {
        return 1000;
    }
    let len = q.chars.len();
    let mut best = 0;
    if d.name.starts_with(&q.text) {
        best = best.max(920 - (d.name_chars.len() - len).min(40) as i32);
    }
    if let Some(byte) = d.name.find(&q.text) {
        let idx = d.name[..byte].chars().count();
        best = best.max(840 - (idx * 3).min(60) as i32);
    }
    if len >= 3 && d.pkg.contains(&q.text) {
        best = best.max(560);
    }
    if best >= 840 {
        return best;
    }
    best = best.max(token_score(d, &q.chars, slack));
    let allowed = allowed_errors(len, slack);
    if allowed > 0 && !d.name_chars.is_empty() {
        let dist = approx_substring(&q.chars, &d.name_chars, allowed);
        if dist <= allowed {
            best = best.max(700 - 90 * dist as i32);
        }
    }
    if slack > 0 && len >= 3 && !d.name_chars.is_empty() {
        if let Some(gaps) = subsequence_gaps(&q.chars, &d.name_chars) {
            best = best.max(300 - (gaps * 6).min(150) as i32);
        }
    }
    if len >= 3 && d.summary.contains(&q.text) {
        best = best.max(260);
    }
    if len >= 3 && d.categories.contains(&q.text) {
        best = best.max(240);
    }
    best
}

fn token_match(d: &Doc, t: &[char], slack: usize) -> i32 {
    let mut best = 0;
    let allowed = allowed_errors(t.len(), slack);
    for (pi, pool) in [&d.name_tokens, &d.pkg_tokens, &d.summary_tokens].iter().enumerate() {
        let weight = if pi == 0 { 0 } else { -10 };
        for w in pool.iter() {
            let base = if w.as_slice() == t {
                100
            } else if w.starts_with(t) {
                85
            } else if t.len() >= 3 && w.windows(t.len()).any(|x| x == t) {
                70
            } else if allowed > 0 && t.len() >= 4 && w.len() >= 3 && best < 55 + weight
                && approx_substring(t, w, allowed) <= allowed
            {
                55
            } else {
                continue;
            };
            best = best.max(base + weight);
        }
    }
    best
}

fn multi_token_score(d: &Doc, q: &[Word], slack: usize) -> i32 {
    let mut total = 0;
    for t in q {
        let s = token_match(d, t, slack);
        if s == 0 {
            return 0;
        }
        total += s;
    }
    380 + total / q.len() as i32
}

fn rank(docs: &[Doc], vars: &[Query], words: &[Word], slack: usize) -> Vec<(usize, i32)> {
    let mut hits: Vec<(usize, i32)> = docs
        .par_iter()
        .enumerate()
        .filter_map(|(i, d)| {
            let mut best = vars.iter().map(|v| score_doc(d, v, slack)).max().unwrap_or(0);
            if words.len() >= 2 {
                best = best.max(multi_token_score(d, words, slack));
            }
            (best > 0).then_some((i, best))
        })
        .collect();
    hits.sort_by(|a, b| {
        b.1.cmp(&a.1)
            .then_with(|| docs[a.0].order.cmp(&docs[b.0].order))
            .then(a.0.cmp(&b.0))
    });
    hits.truncate(MAX_RESULTS);
    hits
}

pub fn search(docs: &[Doc], raw: &str) -> Vec<i32> {
    let vars = variants(raw);
    if vars.is_empty() {
        return Vec::new();
    }
    let words = tokens(raw);
    let mut hits = rank(docs, &vars, &words, 0);
    if hits.is_empty() {
        hits = rank(docs, &vars, &words, 1);
    }
    hits.into_iter().map(|h| h.0 as i32).collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn docs() -> Vec<Doc> {
        vec![
            Doc::new("NewPipe", "org.schabi.newpipe", "Lightweight YouTube frontend", "Multimedia"),
            Doc::new("Termux", "com.termux", "Terminal emulator", "Development"),
            Doc::new("AntennaPod", "de.danoeh.antennapod", "Podcast manager", "Multimedia"),
        ]
    }

    #[test]
    fn exact_typo_layout_and_empty() {
        let d = docs();
        assert_eq!(search(&d, "termux")[0], 1);
        assert_eq!(search(&d, "newpiep")[0], 0);
        assert_eq!(search(&d, "فثقئعط")[0], 1);
        assert_eq!(search(&d, "antenna pod")[0], 2);
        assert!(search(&d, "  ").is_empty());
    }
}
