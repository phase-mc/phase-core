//! `fabric.mod.json`: id, версия, `depends`/`breaks` и проверка предикатов версий так же,
//! как это делает Fabric Loader (массив — «или», пробел — «и», `*`, `=`, `>=`, `<=`, `>`, `<`,
//! `~`, `^`, `1.2.x`).

use serde::{Deserialize, Serialize};
use std::cmp::Ordering;
use std::collections::{BTreeMap, BTreeSet};
use std::io::{Read, Seek};
use std::path::Path;

const MAX_JSON: u64 = 256 * 1024;

#[derive(Serialize, Deserialize, Debug, Clone, PartialEq, Default)]
pub struct FabricMeta {
    pub id: String,
    #[serde(default)]
    pub name: String,
    pub version: String,
    #[serde(default)]
    pub provides: Vec<String>,
    /// id → варианты (любой подходит).
    #[serde(default)]
    pub depends: BTreeMap<String, Vec<String>>,
    #[serde(default)]
    pub breaks: BTreeMap<String, Vec<String>>,
    /// `*`, `client` или `server`; пусто — не указано.
    #[serde(default)]
    pub environment: String,
}

fn preds(v: &serde_json::Value) -> Option<Vec<String>> {
    match v {
        serde_json::Value::String(s) => Some(vec![s.clone()]),
        serde_json::Value::Array(a) => Some(a.iter().filter_map(|x| x.as_str().map(String::from)).collect()),
        _ => None,
    }
}

fn pred_map(v: Option<&serde_json::Value>) -> BTreeMap<String, Vec<String>> {
    v.and_then(|x| x.as_object())
        .map(|o| o.iter().filter_map(|(k, v)| Some((k.clone(), preds(v)?))).collect())
        .unwrap_or_default()
}

fn parse_value(text: &str) -> Option<serde_json::Value> {
    let text = text.trim_start_matches('\u{feff}');
    // Переносы строк внутри значений Fabric принимает, а строгий разбор — нет.
    serde_json::from_str(text).or_else(|_| serde_json::from_str(&text.replace(|c: char| c.is_control(), " "))).ok()
}

pub fn parse_json(text: &str) -> Option<FabricMeta> {
    let v = parse_value(text)?;
    let id = v.get("id")?.as_str()?.trim().to_string();
    let version = v.get("version")?.as_str()?.trim().to_string();
    if id.is_empty() || version.is_empty() {
        return None;
    }
    let provides = v
        .get("provides")
        .and_then(|p| p.as_array())
        .map(|a| a.iter().filter_map(|x| x.as_str().map(String::from)).collect())
        .unwrap_or_default();
    let name = v
        .get("name")
        .and_then(|n| n.as_str())
        .map(|n| n.trim().to_string())
        .filter(|n| !n.is_empty() && !n.contains("${"))
        .unwrap_or_default();
    Some(FabricMeta {
        id,
        name,
        version,
        provides,
        depends: pred_map(v.get("depends")),
        breaks: pred_map(v.get("breaks")),
        environment: v.get("environment").and_then(|e| e.as_str()).unwrap_or_default().to_string(),
    })
}

pub fn read_zip<R: Read + Seek>(reader: R) -> Option<FabricMeta> {
    let mut zip = zip::ZipArchive::new(reader).ok()?;
    let entry = zip.by_name("fabric.mod.json").ok()?;
    if entry.size() > MAX_JSON {
        return None;
    }
    let mut text = String::new();
    entry.take(MAX_JSON).read_to_string(&mut text).ok()?;
    parse_json(&text)
}

/// Мод ли это для Fabric, даже если его описание не разобралось.
pub fn is_fabric_jar(path: &Path) -> bool {
    let zip = std::fs::File::open(path).ok().and_then(|f| zip::ZipArchive::new(f).ok());
    zip.is_some_and(|mut z| z.by_name("fabric.mod.json").is_ok())
}

pub fn read_jar(path: &Path) -> Option<FabricMeta> {
    read_zip(std::fs::File::open(path).ok()?)
}

/// Мод и библиотеки, вложенные в его jar (`META-INF/jars/*.jar`), вместе с вложенными в них.
pub fn read_jar_with_nested(path: &Path) -> Option<(FabricMeta, Vec<FabricMeta>)> {
    let meta = read_jar(path)?;
    let mut nested = Vec::new();
    collect_nested(std::fs::File::open(path).ok()?, 3, &mut nested);
    Some((meta, nested))
}

fn nested_paths<R: Read + Seek>(zip: &mut zip::ZipArchive<R>) -> Vec<String> {
    let Ok(entry) = zip.by_name("fabric.mod.json") else { return Vec::new() };
    let mut text = String::new();
    if entry.take(MAX_JSON).read_to_string(&mut text).is_err() {
        return Vec::new();
    }
    let jars = parse_value(&text).and_then(|v| v.get("jars")?.as_array().cloned()).unwrap_or_default();
    jars.iter().filter_map(|j| Some(j.get("file")?.as_str()?.to_string())).collect()
}

fn collect_nested<R: Read + Seek>(reader: R, depth: u8, nested: &mut Vec<FabricMeta>) {
    const MAX_NESTED: u64 = 32 << 20;
    let Ok(mut zip) = zip::ZipArchive::new(reader) else { return };
    // Обычно библиотеки лежат в META-INF/jars, но Fabric берёт путь из описания мода.
    let listed = nested_paths(&mut zip);
    for i in 0..zip.len() {
        let Ok(entry) = zip.by_index(i) else { continue };
        let inner = entry.name().is_ok_and(|n| n.ends_with(".jar") && (n.starts_with("META-INF/jars/") || listed.iter().any(|l| *l == *n)));
        if !inner || entry.size() > MAX_NESTED {
            continue;
        }
        let mut bytes = Vec::new();
        if entry.take(MAX_NESTED).read_to_end(&mut bytes).is_ok() {
            nested.extend(read_jar_bytes(&bytes));
            if depth > 1 {
                collect_nested(std::io::Cursor::new(&bytes), depth - 1, nested);
            }
        }
    }
}

/// Связи мода: на какие id отвечает (свой, `provides`, вложенные библиотеки) и какие ему нужны.
#[derive(Debug, Clone, Default)]
pub struct Links {
    pub id: String,
    pub answers: BTreeSet<String>,
    pub needs: BTreeSet<String>,
}

impl Links {
    pub fn new(meta: &FabricMeta, nested: &[FabricMeta]) -> Self {
        let answers = std::iter::once(meta).chain(nested).flat_map(|m| std::iter::once(&m.id).chain(&m.provides)).cloned();
        Self { id: meta.id.clone(), answers: answers.collect(), needs: meta.depends.keys().cloned().collect() }
    }
}

/// `off` вместе со всеми, кто без них не запустится. Зависимость, на которую не отвечает никто из `mods`, не в счёт.
pub fn with_dependents(mods: &[&Links], off: &BTreeSet<String>) -> BTreeSet<String> {
    let mut off = off.clone();
    loop {
        let answered = |id: &String, all: bool| mods.iter().any(|m| (all || !off.contains(&m.id)) && m.answers.contains(id));
        let more: Vec<String> = mods
            .iter()
            .filter(|m| !off.contains(&m.id) && m.needs.iter().any(|n| answered(n, true) && !answered(n, false)))
            .map(|m| m.id.clone())
            .collect();
        if more.is_empty() {
            return off;
        }
        off.extend(more);
    }
}

pub fn read_jar_bytes(bytes: &[u8]) -> Option<FabricMeta> {
    read_zip(std::io::Cursor::new(bytes))
}

impl FabricMeta {
    /// Отвечает ли мод на этот id (свой id или `provides`).
    pub fn answers_to(&self, id: &str) -> bool {
        self.id == id || self.provides.iter().any(|p| p == id)
    }

    /// Имя для сообщений: `name`, иначе id.
    pub fn label(&self) -> &str {
        if self.name.is_empty() {
            &self.id
        } else {
            &self.name
        }
    }
}

/// Почему `a` и `b` не уживаются вместе; `None` — совместимы.
pub fn conflict(a: &FabricMeta, b: &FabricMeta) -> Option<String> {
    for (x, y) in [(a, b), (b, a)] {
        for (id, alts) in &x.depends {
            if y.answers_to(id) && !matches_any(&y.version, alts) {
                return Some(format!("{} {} требует {} {}", x.label(), x.version, y.label(), alts.join(" или ")));
            }
        }
        for (id, alts) in &x.breaks {
            if y.answers_to(id) && matches_any(&y.version, alts) {
                return Some(format!("{} {} несовместим с {} {}", x.label(), x.version, y.label(), y.version));
            }
        }
    }
    None
}

// ---------- версии ----------

#[derive(Debug, Clone, PartialEq)]
struct SemVer {
    /// `None` — подстановка `x`/`*` (только в предикатах, только последней).
    parts: Vec<Option<u64>>,
    pre: Option<String>,
}

impl SemVer {
    fn parse(s: &str, allow_wildcard: bool) -> Option<SemVer> {
        let s = s.split_once('+').map(|(a, _)| a).unwrap_or(s);
        let (core, pre) = match s.split_once('-') {
            Some((c, p)) => (c, Some(p.to_string())),
            None => (s, None),
        };
        // Пустой пре-релиз (`1.21.11-`) — законная запись Fabric: раньше любой сборки этой версии.
        if core.is_empty() {
            return None;
        }
        let mut parts = Vec::new();
        for c in core.split('.') {
            if allow_wildcard && matches!(c, "x" | "X" | "*") {
                parts.push(None);
            } else if !c.is_empty() && c.bytes().all(|b| b.is_ascii_digit()) && c.len() <= 18 {
                if parts.last().is_some_and(|p: &Option<u64>| p.is_none()) {
                    return None;
                }
                parts.push(Some(c.parse().ok()?));
            } else {
                return None;
            }
        }
        // `1.x.x` — то же, что `1.x`; в начале и вместе с пре-релизом Fabric подстановку не принимает.
        if let Some(first) = parts.iter().position(|p| p.is_none()) {
            if first == 0 || pre.is_some() {
                return None;
            }
            parts.truncate(first + 1);
        }
        Some(SemVer { parts, pre })
    }

    fn part(&self, i: usize) -> u64 {
        self.parts.get(i).copied().flatten().unwrap_or(0)
    }

    fn has_wildcard(&self) -> bool {
        self.parts.iter().any(|p| p.is_none())
    }

    fn cmp(&self, o: &SemVer) -> Ordering {
        for i in 0..self.parts.len().max(o.parts.len()) {
            let (a, b) = (self.parts.get(i).copied().unwrap_or(Some(0)), o.parts.get(i).copied().unwrap_or(Some(0)));
            if let (Some(a), Some(b)) = (a, b) {
                match a.cmp(&b) {
                    Ordering::Equal => {}
                    ord => return ord,
                }
            }
        }
        match (&self.pre, &o.pre) {
            (None, None) => Ordering::Equal,
            (Some(_), None) => Ordering::Less,
            (None, Some(_)) => Ordering::Greater,
            (Some(a), Some(b)) => cmp_pre(a, b),
        }
    }
}

fn cmp_pre(a: &str, b: &str) -> Ordering {
    if a != b && (a.is_empty() || b.is_empty()) {
        return if a.is_empty() { Ordering::Less } else { Ordering::Greater };
    }
    let num = |s: &str| (!s.is_empty() && s.bytes().all(|c| c.is_ascii_digit())).then(|| s.parse::<u64>().ok()).flatten();
    let (mut ia, mut ib) = (a.split('.'), b.split('.'));
    loop {
        match (ia.next(), ib.next()) {
            (None, None) => return Ordering::Equal,
            (Some(_), None) => return Ordering::Greater,
            (None, Some(_)) => return Ordering::Less,
            (Some(x), Some(y)) if x == y => {}
            (Some(x), Some(y)) => {
                return match (num(x), num(y)) {
                    (Some(p), Some(q)) => p.cmp(&q),
                    (Some(_), None) => Ordering::Less,
                    (None, Some(_)) => Ordering::Greater,
                    (None, None) => x.cmp(y),
                }
            }
        }
    }
}

/// Семантическая ли версия: только такие можно сравнивать.
pub fn is_semver(version: &str) -> bool {
    SemVer::parse(version, false).is_some()
}

/// Подходит ли версия хотя бы под один вариант.
pub fn matches_any(version: &str, alts: &[String]) -> bool {
    alts.iter().any(|p| matches(version, p))
}

/// Порядок двух версий; несемантическая считается старее любой семантической.
pub fn compare(a: &str, b: &str) -> Ordering {
    match (SemVer::parse(a, false), SemVer::parse(b, false)) {
        (Some(a), Some(b)) => a.cmp(&b),
        (a, b) => a.is_some().cmp(&b.is_some()),
    }
}

/// Подходит ли версия под предикат (термы через пробел — все сразу).
/// Непонятный предикат не блокирует: судить о нём будет сам Fabric Loader.
pub fn matches(version: &str, predicate: &str) -> bool {
    predicate.split_whitespace().all(|term| term == "*" || matches_term(version, term))
}

fn matches_term(version: &str, term: &str) -> bool {
    const OPS: [&str; 7] = [">=", "<=", ">", "<", "=", "~", "^"];
    let (op, rest) = OPS
        .iter()
        .find_map(|op| term.strip_prefix(op).map(|r| (*op, r)))
        .unwrap_or(("=", term));
    let Some(want) = SemVer::parse(rest, true) else {
        // Несемантическая версия: Fabric сравнивает только на равенство.
        return !matches!(op, "=" | ">=" | "<=") || version == rest;
    };
    let Some(have) = SemVer::parse(version, false) else {
        return false;
    };
    if want.has_wildcard() {
        // `1.2.x` — те же компоненты до подстановки; с операторами, кроме `=`, Fabric его не принимает.
        if op != "=" {
            return true;
        }
        return want.parts.iter().enumerate().all(|(i, p)| p.is_none_or(|p| have.part(i) == p));
    }
    let ord = have.cmp(&want);
    match op {
        ">=" => ord != Ordering::Less,
        "<=" => ord != Ordering::Greater,
        ">" => ord == Ordering::Greater,
        "<" => ord == Ordering::Less,
        "~" => ord != Ordering::Less && have.part(0) == want.part(0) && have.part(1) == want.part(1),
        "^" => ord != Ordering::Less && have.part(0) == want.part(0),
        _ => ord == Ordering::Equal,
    }
}

/// Jar с одним `fabric.mod.json` (для тестов).
#[cfg(test)]
pub fn test_jar(json: &str) -> Vec<u8> {
    test_jar_with(json, &[])
}

/// То же с вложенными библиотеками: имя файла и его `fabric.mod.json`.
#[cfg(test)]
pub fn test_jar_with(json: &str, nested: &[(&str, &str)]) -> Vec<u8> {
    use std::io::Write;
    let mut buf = std::io::Cursor::new(Vec::new());
    {
        let mut z = zip::ZipWriter::new(&mut buf);
        let options = zip::write::SimpleFileOptions::default();
        z.start_file("fabric.mod.json", options).unwrap();
        z.write_all(json.as_bytes()).unwrap();
        for (name, inner) in nested {
            z.start_file(format!("META-INF/jars/{name}.jar"), options).unwrap();
            z.write_all(&test_jar(inner)).unwrap();
        }
        z.finish().unwrap();
    }
    buf.into_inner()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn exact_versions_ignore_build_metadata() {
        assert!(matches("0.8.14+mc1.21.1", "=0.8.14+mc1.21.1"));
        assert!(matches("0.8.14+mc1.21.1", "0.8.14+mc1.21.1"));
        assert!(!matches("0.8.15+mc1.21.1", "=0.8.14+mc1.21.1"));
        assert!(!matches("0.8.14+mc1.21.1", "0.8.15+mc1.21.1"));
        assert!(matches("1.0", "1.0.0"));
    }

    #[test]
    fn ranges_wildcards_and_conjunctions() {
        assert!(matches("0.8.15+mc1.21.1", "0.8.x"));
        assert!(matches("0.8.0", "0.8.x"));
        assert!(!matches("0.9.0", "0.8.x"));
        assert!(matches("1.20.1", "1.x.x") && !matches("2.0", "1.x.x"));
        assert!(matches("0.20.1", ">=0.20.1"));
        assert!(!matches("0.17.2", ">=0.20.1"));
        assert!(matches("1.8.13", "<1.8.14"));
        assert!(matches("1.2.9", "~1.2.3"));
        assert!(!matches("1.3.0", "~1.2.3"));
        assert!(matches("1.9.0", "^1.2.3"));
        assert!(!matches("2.0.0", "^1.2.3"));
        assert!(matches("1.5.0", ">=1.2 <2"));
        assert!(!matches("2.1.0", ">=1.2 <2"));
        assert!(matches("anything", "*"));
        assert!(matches_any("1.21.1", &["1.21".into(), "1.21.1".into()]));
    }

    /// Так пишет Fabric API в `depends.minecraft`.
    #[test]
    fn trailing_dash_means_the_lowest_prerelease() {
        assert!(matches("1.21.11", ">=1.21.11- <1.21.12-"));
        assert!(matches("1.21.1", ">=1.21- <1.21.2-"));
        assert!(!matches("1.21.2", ">=1.21- <1.21.2-"));
        assert!(!matches("1.21.1", ">=1.21.11-"));
        assert!(matches("1.21.11-pre.1", ">=1.21.11-") && matches("1.21.11-1", ">1.21.11-"));
    }

    #[test]
    fn prereleases_sort_before_releases() {
        assert!(matches("0.8.14-beta.3", "<0.8.14"));
        assert!(matches("0.8.14-beta.10", ">0.8.14-beta.3"));
        assert!(!matches("0.8.14-beta.3", ">=0.8.14"));
        assert!(matches("1.8.14-beta.1+mc1.21.1", ">=1.8.13"));
    }

    #[test]
    fn non_semantic_versions_compare_by_equality() {
        assert!(matches("abc", "abc"));
        assert!(!matches("abc", "abd"));
        assert!(!matches("abc", ">=1.0"));
    }

    #[test]
    fn a_line_break_inside_a_value_is_not_an_error() {
        let m = parse_json("{\"id\":\"a\",\n\"version\":\"1\",\"description\":\"one\ntwo\"}").unwrap();
        assert_eq!((m.id.as_str(), m.version.as_str()), ("a", "1"));
    }

    fn meta(json: &str) -> FabricMeta {
        parse_json(json).unwrap()
    }

    #[test]
    fn finds_pinned_dependency_conflicts() {
        let sodium = meta(r#"{"id":"sodium","version":"0.8.15+mc1.21.1","breaks":{"iris":"<1.8.13"}}"#);
        let rso = meta(r#"{"id":"reeses-sodium-options","version":"2.2.7+mc1.21.1","depends":{"sodium":"=0.8.14+mc1.21.1"}}"#);
        let extra = meta(r#"{"id":"sodium-extra","version":"0.9.7+mc1.21.1","depends":{"sodium":"0.8.15+mc1.21.1"}}"#);
        let old_iris = meta(r#"{"id":"iris","version":"1.8.8+mc1.21.1","depends":{"sodium":["0.8.x"]}}"#);
        let iris = meta(r#"{"id":"iris","version":"1.8.14-beta.1+mc1.21.1","depends":{"sodium":["0.8.x"]}}"#);
        assert!(conflict(&sodium, &rso).unwrap().contains("требует sodium =0.8.14"));
        assert!(conflict(&rso, &sodium).is_some());
        assert!(conflict(&sodium, &extra).is_none());
        assert!(conflict(&sodium, &old_iris).unwrap().contains("несовместим"));
        assert!(conflict(&sodium, &iris).is_none());
        let provider = meta(r#"{"id":"other","version":"0.8.14","provides":["sodium"]}"#);
        assert!(conflict(&provider, &rso).is_none());
    }

    #[test]
    fn reads_meta_from_a_jar() {
        let jar = test_jar("\u{feff}{\"id\":\"a\",\"name\":\"A mod\",\"version\":\"1.0\",\"depends\":{\"b\":[\">=2\",\"1.x\"]}}");
        let m = read_jar_bytes(&jar).unwrap();
        assert_eq!(m.label(), "A mod");
        assert_eq!(m.id, "a");
        assert_eq!(m.depends["b"], vec![">=2".to_string(), "1.x".to_string()]);
        assert!(read_jar_bytes(b"not a zip").is_none());
        assert!(parse_json(r#"{"id":"","version":"1"}"#).is_none());
    }
}
