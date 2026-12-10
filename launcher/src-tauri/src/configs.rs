//! Конфиги Phase (`<gameDir>/config/phase-core/configs/<id>.json`) и код обмена `PHASE1:`.
//!
//! Ошибки для фронтенда — `invalid_input` с текстом `<причина>: <пояснение>`: причина — короткое
//! слово из фиксированного набора, по нему интерфейс показывает понятный текст на своём языке.

use crate::error::{ApiError, ApiResult};
use crate::net;
use crate::paths::{self, config_dir};
use crate::settings::Accent;
use base64::Engine;
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};
use std::io::{Read, Write};
use std::path::{Path, PathBuf};

pub const CODE_PREFIX: &str = "PHASE1:";
/// Код длиннее — отказ.
pub const MAX_CODE_BYTES: usize = 16 * 1024;
/// Распакованный JSON и файл конфига больше — отказ.
pub const MAX_JSON_BYTES: usize = 256 * 1024;
pub const MAX_CONFIGS: usize = 100;
pub const MAX_NAME_CHARS: usize = 40;
const KIND: &str = "phase-config";
/// Встроенные конфиги мода; пользовательский файл с таким id не создаётся.
const BUILTIN_PREFIX: &str = "phase-";

#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum HudStyle {
    Plate,
    Glass,
    Line,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ConfigInfo {
    pub id: String,
    pub name: String,
    /// Встроенные конфиги живут в моде, лаунчер их не перечисляет — здесь всегда `false`.
    pub built_in: bool,
    pub updated_at: Option<i64>,
    pub accent: Option<Accent>,
    pub hud_style: Option<HudStyle>,
    pub enabled_modules: u32,
}

/// Ошибка ввода с причиной для интерфейса.
pub fn reason(tag: &str, text: &str) -> ApiError {
    ApiError::invalid_input(format!("{tag}: {text}"))
}

pub fn valid_name(name: &str) -> bool {
    let n = name.chars().count();
    (1..=MAX_NAME_CHARS).contains(&n)
        && !name.chars().any(|c| c.is_control() || is_format(c))
        && !name.trim().is_empty()
}

/// Невидимые символы формата, которые мод выбрасывает из имени при чтении (как `Character.FORMAT`,
/// разделители строк и абзацев): мягкий перенос, нулевой ширины, направление текста, BOM, теги.
fn is_format(c: char) -> bool {
    matches!(c,
        '\u{AD}' | '\u{600}'..='\u{605}' | '\u{61C}' | '\u{6DD}' | '\u{70F}' | '\u{890}'..='\u{891}'
        | '\u{8E2}' | '\u{180E}' | '\u{200B}'..='\u{200F}' | '\u{2028}'..='\u{202E}'
        | '\u{2060}'..='\u{2064}' | '\u{2066}'..='\u{206F}' | '\u{FEFF}' | '\u{FFF9}'..='\u{FFFB}'
        | '\u{110BD}' | '\u{110CD}' | '\u{13430}'..='\u{1343F}' | '\u{1BCA0}'..='\u{1BCA3}'
        | '\u{1D173}'..='\u{1D17A}' | '\u{E0001}' | '\u{E0020}'..='\u{E007F}')
}

fn configs_dir(game_dir: &Path, create: bool) -> ApiResult<Option<PathBuf>> {
    paths::safe_subdir(&config_dir(game_dir), &["configs"], create)
        .or_else(|e| if create { Err(e) } else { Ok(None) })
        .map_err(Into::into)
}

/// Папка конфигов, созданная при необходимости (перед запуском и при записи).
pub fn ensure_dir(game_dir: &Path) -> ApiResult<PathBuf> {
    configs_dir(game_dir, true)?.ok_or_else(|| ApiError::not_found("Папка конфигов недоступна"))
}

/// id из имени: латиница, цифры, кириллица транслитом, остальное → `-`; всегда `[a-z0-9-]{1,40}`
/// и никогда не `phase-…`.
pub fn id_base(name: &str) -> String {
    let mut out = String::new();
    let mut dash = true;
    for c in name.chars().flat_map(char::to_lowercase) {
        if c.is_ascii_alphanumeric() {
            out.push(c);
            dash = false;
        } else if let Some(t) = paths::translit(c) {
            if !t.is_empty() {
                out.push_str(t);
                dash = false;
            }
        } else if !dash {
            out.push('-');
            dash = true;
        }
    }
    let mut id = cut(out.trim_matches('-'), 40);
    if id.is_empty() {
        id = "config".into();
    }
    if id == "phase" || id.starts_with(BUILTIN_PREFIX) {
        id = cut(&format!("my-{id}"), 40);
    }
    id
}

/// Первые `max` байт ASCII-строки без дефиса на конце.
fn cut(s: &str, max: usize) -> String {
    s[..s.len().min(max)].trim_end_matches('-').to_string()
}

/// Свободный id: `base`, затем `base-2`, `base-3`… в пределах 40 символов.
pub fn unique_id(base: &str, taken: &dyn Fn(&str) -> bool) -> ApiResult<String> {
    if !taken(base) {
        return Ok(base.to_string());
    }
    for n in 2..=(MAX_CONFIGS as u32 + 2) {
        let suffix = format!("-{n}");
        let id = format!("{}{suffix}", cut(base, 40 - suffix.len()));
        if !taken(&id) {
            return Ok(id);
        }
    }
    Err(reason("limit", "Не нашлось свободного имени файла"))
}

fn file_of(dir: &Path, id: &str) -> PathBuf {
    dir.join(format!("{id}.json"))
}

fn exists(dir: &Path, id: &str) -> bool {
    std::fs::symlink_metadata(file_of(dir, id)).is_ok()
}

/// Конфиг из файла: обычный файл ≤ 256 КБ, объект с `kind = "phase-config"`.
fn read_object(path: &Path) -> Option<Map<String, Value>> {
    let len = paths::regular_file_len(path)?;
    if len as usize > MAX_JSON_BYTES {
        return None;
    }
    let bytes = std::fs::read(path).ok()?;
    match serde_json::from_slice::<Value>(&bytes).ok()? {
        Value::Object(obj) if obj.get("kind").and_then(Value::as_str) == Some(KIND) => Some(obj),
        _ => None,
    }
}

fn info_of(id: &str, obj: &Map<String, Value>) -> ConfigInfo {
    let name = obj
        .get("name")
        .and_then(Value::as_str)
        .filter(|n| valid_name(n))
        .unwrap_or(id)
        .to_string();
    let enabled_modules = obj
        .get("modules")
        .and_then(Value::as_object)
        .map(|m| m.values().filter(|v| v.get("enabled").and_then(Value::as_bool) == Some(true)).count() as u32)
        .unwrap_or(0);
    ConfigInfo {
        id: id.to_string(),
        name,
        built_in: false,
        updated_at: obj.get("updatedAt").and_then(Value::as_i64),
        accent: obj.get("accent").and_then(|v| serde_json::from_value(v.clone()).ok()),
        hud_style: obj.get("hudStyle").and_then(|v| serde_json::from_value(v.clone()).ok()),
        enabled_modules,
    }
}

/// id файлов конфигов в папке (без проверки содержимого).
fn ids_in(dir: &Path) -> Vec<String> {
    let Ok(entries) = std::fs::read_dir(dir) else {
        return Vec::new();
    };
    entries
        .flatten()
        .filter_map(|e| {
            let name = e.file_name().to_str()?.to_string();
            let id = name.strip_suffix(".json")?;
            (paths::is_safe_id(id) && !id.starts_with(BUILTIN_PREFIX)).then(|| id.to_string())
        })
        .collect()
}

/// Конфиги профиля, новые сверху; битые пропускаются, не больше 100.
pub fn list(game_dir: &Path) -> Vec<ConfigInfo> {
    let Ok(Some(dir)) = configs_dir(game_dir, false) else {
        return Vec::new();
    };
    let mut ids = ids_in(&dir);
    ids.sort();
    let mut out: Vec<ConfigInfo> = ids
        .iter()
        .filter_map(|id| read_object(&file_of(&dir, id)).map(|o| info_of(id, &o)))
        .take(MAX_CONFIGS)
        .collect();
    out.sort_by(|a, b| {
        b.updated_at
            .unwrap_or(i64::MIN)
            .cmp(&a.updated_at.unwrap_or(i64::MIN))
            .then_with(|| a.name.to_lowercase().cmp(&b.name.to_lowercase()))
    });
    out
}

// ---------------------------------------------------------------- код обмена

/// Разбирает код `PHASE1:` с лимитами: код ≤ 16 КБ, распаковка ≤ 256 КБ (без «zip-бомб»),
/// JSON-объект с `kind = "phase-config"` и допустимым `name`.
pub fn decode(code: &str) -> ApiResult<Map<String, Value>> {
    if code.len() > MAX_CODE_BYTES * 4 {
        return Err(reason("too_long", "Код длиннее 16 КБ"));
    }
    // Код могли перенести по строкам при пересылке.
    let compact: String = code.chars().filter(|c| !c.is_whitespace()).collect();
    if compact.is_empty() {
        return Err(reason("empty", "Вставь код конфига"));
    }
    if compact.len() > MAX_CODE_BYTES {
        return Err(reason("too_long", "Код длиннее 16 КБ"));
    }
    let body = compact
        .strip_prefix(CODE_PREFIX)
        .ok_or_else(|| reason("prefix", "Код конфига Phase начинается с PHASE1:"))?;
    let raw = base64::engine::general_purpose::URL_SAFE_NO_PAD
        .decode(body.trim_end_matches('='))
        .map_err(|_| reason("corrupt", "Код повреждён: лишние символы или он обрезан"))?;
    let mut json = Vec::new();
    flate2::read::ZlibDecoder::new(&raw[..])
        .take(MAX_JSON_BYTES as u64 + 1)
        .read_to_end(&mut json)
        .map_err(|_| reason("corrupt", "Код повреждён: не удалось распаковать"))?;
    if json.len() > MAX_JSON_BYTES {
        return Err(reason("too_big", "Конфиг в коде больше 256 КБ"));
    }
    let value: Value =
        serde_json::from_slice(&json).map_err(|_| reason("corrupt", "Код повреждён: внутри не JSON"))?;
    let Value::Object(obj) = value else {
        return Err(reason("not_config", "Внутри кода не конфиг Phase"));
    };
    if obj.get("kind").and_then(Value::as_str) != Some(KIND) {
        return Err(reason("not_config", "Внутри кода не конфиг Phase"));
    }
    if !obj.get("name").and_then(Value::as_str).is_some_and(valid_name) {
        return Err(reason("bad_name", "Имя конфига — от 1 до 40 символов"));
    }
    if obj.get("modules").is_some_and(|m| !m.is_object()) {
        return Err(reason("not_config", "В конфиге испорчен список модулей"));
    }
    Ok(obj)
}

/// Код `PHASE1:` без `createdAt`/`updatedAt`.
pub fn encode(obj: &Map<String, Value>) -> ApiResult<String> {
    let mut clean = obj.clone();
    clean.remove("createdAt");
    clean.remove("updatedAt");
    let json = serde_json::to_vec(&Value::Object(clean)).map_err(|e| ApiError::invalid_input(e.to_string()))?;
    let mut z = flate2::write::ZlibEncoder::new(Vec::new(), flate2::Compression::best());
    z.write_all(&json)?;
    let packed = z.finish()?;
    let code = format!(
        "{CODE_PREFIX}{}",
        base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(packed)
    );
    if code.len() > MAX_CODE_BYTES {
        return Err(reason("too_long", "Конфиг слишком большой для кода"));
    }
    Ok(code)
}

/// Записывает конфиг новым файлом с id из имени; возвращает id.
fn write_new(dir: &Path, obj: &Map<String, Value>, base: &str) -> ApiResult<String> {
    if ids_in(dir).len() >= MAX_CONFIGS {
        return Err(reason("limit", "В профиле уже 100 конфигов"));
    }
    let id = unique_id(base, &|c| exists(dir, c))?;
    let value = Value::Object(obj.clone());
    let pretty = serde_json::to_string_pretty(&value).map_err(|e| ApiError::invalid_input(e.to_string()))?;
    let text = if pretty.len() <= MAX_JSON_BYTES {
        pretty
    } else {
        serde_json::to_string(&value).map_err(|e| ApiError::invalid_input(e.to_string()))?
    };
    if text.len() > MAX_JSON_BYTES {
        return Err(reason("too_big", "Конфиг больше 256 КБ"));
    }
    net::write_atomic(&file_of(dir, &id), text.as_bytes())?;
    Ok(id)
}

/// Импорт кода в профиль: новый файл, `createdAt = updatedAt = now`. Возвращает id.
pub fn import_code(game_dir: &Path, code: &str, now: i64) -> ApiResult<String> {
    let mut obj = decode(code)?;
    obj.remove("createdAt");
    obj.remove("updatedAt");
    obj.entry("schema").or_insert(Value::from(1));
    obj.insert("createdAt".into(), Value::from(now));
    obj.insert("updatedAt".into(), Value::from(now));
    let name = obj.get("name").and_then(Value::as_str).unwrap_or_default().to_string();
    let dir = ensure_dir(game_dir)?;
    write_new(&dir, &obj, &id_base(&name))
}

fn read_existing(game_dir: &Path, id: &str) -> ApiResult<Map<String, Value>> {
    if !paths::is_safe_id(id) || id.starts_with(BUILTIN_PREFIX) {
        return Err(ApiError::invalid_input("Некорректный id конфига"));
    }
    let dir = configs_dir(game_dir, false)?.ok_or_else(|| ApiError::not_found("Конфиг не найден"))?;
    read_object(&file_of(&dir, id)).ok_or_else(|| ApiError::not_found("Конфиг не найден"))
}

pub fn export_code(game_dir: &Path, id: &str) -> ApiResult<String> {
    encode(&read_existing(game_dir, id)?)
}

/// Копия конфига в другой профиль; совпадение id — суффикс `-2`…
pub fn copy(from_game_dir: &Path, id: &str, to_game_dir: &Path) -> ApiResult<String> {
    let obj = read_existing(from_game_dir, id)?;
    let dir = ensure_dir(to_game_dir)?;
    write_new(&dir, &obj, id)
}

/// Удаляет один файл конфига; отсутствующий — не ошибка.
pub fn delete(game_dir: &Path, id: &str) -> ApiResult<()> {
    if !paths::is_safe_id(id) || id.starts_with(BUILTIN_PREFIX) {
        return Err(ApiError::invalid_input("Некорректный id конфига"));
    }
    let Some(dir) = configs_dir(game_dir, false)? else {
        return Ok(());
    };
    let file = file_of(&dir, id);
    match std::fs::symlink_metadata(&file) {
        Ok(m) if m.file_type().is_file() || m.file_type().is_symlink() => {
            // Ссылку удаляем как ссылку: её цель не трогается.
            std::fs::remove_file(&file)?;
            Ok(())
        }
        Ok(_) => Err(ApiError::invalid_input("Это не файл конфига")),
        Err(_) => Ok(()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::util::TempDir;

    const VECTOR: &str = "PHASE1:eNodTUEKwkAM_IrkvIqCp31FwQfIuk27i9tsaVKxlII37_7Ff9QfmW0gGTIzzMzAPmDnwJ4M3CPVYKEPjnHvMzWxBQPkOlR2_azf31v3taselfLOeyRRJXrUN4z1RaZUrG1yzEp1uR4TMtgZmn4DJHdLqCUyjGiAUSRSW6RlSyieJ9izgWm77F1JPB2O2kc-5EHjJffXhI3AovMHlJdCAw";

    fn tag(e: ApiError) -> String {
        e.message.split(':').next().unwrap_or_default().to_string()
    }

    fn code_of(json: &[u8]) -> String {
        let mut z = flate2::write::ZlibEncoder::new(Vec::new(), flate2::Compression::default());
        z.write_all(json).unwrap();
        format!("{CODE_PREFIX}{}", base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(z.finish().unwrap()))
    }

    #[test]
    fn contract_vector_decodes() {
        let obj = decode(VECTOR).unwrap();
        assert_eq!(obj["name"], "Вечер PvP");
        assert_eq!(obj["kind"], "phase-config");
        let modules = obj["modules"].as_object().unwrap();
        assert_eq!(modules.len(), 1);
        assert_eq!(modules["fps"]["enabled"], true);
        // перенос строк и пробелы по краям не мешают
        let wrapped = format!("  {}\n{}  \n", &VECTOR[..40], &VECTOR[40..]);
        assert_eq!(decode(&wrapped).unwrap(), obj);
    }

    #[test]
    fn contract_vector_imports() {
        let d = TempDir::new("cfg-import");
        let id = import_code(d.path(), VECTOR, 1_000).unwrap();
        assert_eq!(id, "vecher-pvp");
        let all = list(d.path());
        assert_eq!(all.len(), 1);
        let c = &all[0];
        assert_eq!(c.name, "Вечер PvP");
        assert_eq!(c.updated_at, Some(1_000));
        assert_eq!(c.accent, Some(Accent::Ice));
        assert_eq!(c.hud_style, Some(HudStyle::Glass));
        assert_eq!(c.enabled_modules, 1);
        assert!(!c.built_in);
        let v = serde_json::to_value(c).unwrap();
        assert_eq!(v["builtIn"], false);
        assert_eq!(v["hudStyle"], "glass");
        assert_eq!(v["enabledModules"], 1);
        // второй импорт — суффикс
        assert_eq!(import_code(d.path(), VECTOR, 2_000).unwrap(), "vecher-pvp-2");
        assert_eq!(list(d.path())[0].id, "vecher-pvp-2");
        // экспорт без времени и обратно
        let code = export_code(d.path(), "vecher-pvp").unwrap();
        let back = decode(&code).unwrap();
        assert!(back.get("createdAt").is_none() && back.get("updatedAt").is_none());
        assert_eq!(back["name"], "Вечер PvP");
        assert!(matches!(export_code(d.path(), "nope"), Err(e) if e.code == crate::error::ErrorCode::NotFound));
    }

    #[test]
    fn garbage_and_limits() {
        assert_eq!(tag(decode("").unwrap_err()), "empty");
        assert_eq!(tag(decode("   \n").unwrap_err()), "empty");
        assert_eq!(tag(decode("hello").unwrap_err()), "prefix");
        assert_eq!(tag(decode("PHASE2:abc").unwrap_err()), "prefix");
        assert_eq!(tag(decode("PHASE1:@@@").unwrap_err()), "corrupt");
        assert_eq!(tag(decode("PHASE1:aGVsbG8").unwrap_err()), "corrupt");
        assert_eq!(tag(decode(&VECTOR[..VECTOR.len() - 12]).unwrap_err()), "corrupt");
        let long = format!("PHASE1:{}", "A".repeat(MAX_CODE_BYTES));
        assert_eq!(tag(decode(&long).unwrap_err()), "too_long");
        assert_eq!(tag(decode(&"A".repeat(MAX_CODE_BYTES * 5)).unwrap_err()), "too_long");
        // «бомба»: мегабайт пробелов сжимается в килобайт, но распаковка обрывается на 256 КБ
        let mut bomb = b"{\"kind\":\"phase-config\",\"name\":\"x\",\"pad\":\"".to_vec();
        bomb.extend(std::iter::repeat_n(b' ', 1024 * 1024));
        bomb.extend(b"\"}");
        let code = code_of(&bomb);
        assert!(code.len() < MAX_CODE_BYTES);
        assert_eq!(tag(decode(&code).unwrap_err()), "too_big");
        assert_eq!(tag(decode(&code_of(b"[1,2]")).unwrap_err()), "not_config");
        assert_eq!(tag(decode(&code_of(b"not json")).unwrap_err()), "corrupt");
        assert_eq!(tag(decode(&code_of(br#"{"kind":"other","name":"x"}"#)).unwrap_err()), "not_config");
        assert_eq!(tag(decode(&code_of(br#"{"kind":"phase-config"}"#)).unwrap_err()), "bad_name");
        assert_eq!(tag(decode(&code_of(br#"{"kind":"phase-config","name":""}"#)).unwrap_err()), "bad_name");
        assert_eq!(tag(decode(&code_of(br#"{"kind":"phase-config","name":"a\u0007b"}"#)).unwrap_err()), "bad_name");
        let long_name = format!(r#"{{"kind":"phase-config","name":"{}"}}"#, "я".repeat(41));
        assert_eq!(tag(decode(&code_of(long_name.as_bytes())).unwrap_err()), "bad_name");
        let ok_name = format!(r#"{{"kind":"phase-config","name":"{}"}}"#, "я".repeat(40));
        assert!(decode(&code_of(ok_name.as_bytes())).is_ok());
        assert_eq!(
            tag(decode(&code_of(br#"{"kind":"phase-config","name":"x","modules":[]}"#)).unwrap_err()),
            "not_config"
        );
        // глубокая вложенность не роняет разбор
        let deep = format!(r#"{{"kind":"phase-config","name":"x","a":{}{}}}"#, "[".repeat(5000), "]".repeat(5000));
        assert!(decode(&code_of(deep.as_bytes())).is_err());
    }

    #[test]
    fn id_derivation() {
        assert_eq!(id_base("Вечер PvP"), "vecher-pvp");
        assert_eq!(id_base("  My  Config!! "), "my-config");
        assert_eq!(id_base("日本"), "config");
        assert_eq!(id_base("---"), "config");
        assert_eq!(id_base("Phase PvP"), "my-phase-pvp");
        assert_eq!(id_base("phase"), "my-phase");
        assert_eq!(id_base("Хищник щука"), "khishchnik-shchuka");
        assert_eq!(id_base(&format!(" !{}", "y".repeat(45))), "y".repeat(40));
        assert!(!valid_name("a\u{202E}b") && !valid_name("a\u{200B}") && !valid_name("x\u{2028}y"));
        assert!(valid_name("Вечер PvP"));
        assert_eq!(id_base("Phaser"), "phaser");
        let long = id_base(&"abc ".repeat(30));
        assert!(paths::is_safe_id(&long) && !long.ends_with('-'));
        for name in ["Ёжик", "../../etc", "a\\b", "C:x", "x".repeat(200).as_str()] {
            let id = id_base(name);
            assert!(paths::is_safe_id(&id), "{name} → {id}");
        }
        let taken = |c: &str| ["pvp", "pvp-2"].contains(&c);
        assert_eq!(unique_id("pvp", &taken).unwrap(), "pvp-3");
        assert_eq!(unique_id("solo", &taken).unwrap(), "solo");
        let forty = "a".repeat(40);
        let id = unique_id(&forty, &|c| c == forty).unwrap();
        assert_eq!(id.len(), 40);
        assert!(id.ends_with("-2") && paths::is_safe_id(&id));
    }

    #[test]
    fn listing_skips_broken_and_sorts() {
        let d = TempDir::new("cfg-list");
        let dir = ensure_dir(d.path()).unwrap();
        let w = |id: &str, text: &str| std::fs::write(dir.join(format!("{id}.json")), text).unwrap();
        w("old", r#"{"kind":"phase-config","name":"Старый","updatedAt":10,"modules":{"a":{"enabled":true},"b":{"enabled":false}}}"#);
        w("new", r#"{"kind":"phase-config","name":"Новый","updatedAt":20,"accent":"neon","hudStyle":"line"}"#);
        w("nodate", r#"{"kind":"phase-config","name":"Без даты"}"#);
        w("noname", r#"{"kind":"phase-config","name":""}"#);
        w("broken", "{oops");
        w("array", "[]");
        w("foreign", r#"{"kind":"other","name":"x"}"#);
        w("phase-pvp", r#"{"kind":"phase-config","name":"Встроенный"}"#);
        w("Bad_Id", r#"{"kind":"phase-config","name":"x"}"#);
        std::fs::write(dir.join("big.json"), vec![b' '; MAX_JSON_BYTES + 1]).unwrap();
        std::fs::create_dir(dir.join("folder.json")).unwrap();
        let l = list(d.path());
        let ids: Vec<&str> = l.iter().map(|c| c.id.as_str()).collect();
        assert_eq!(ids, ["new", "old", "noname", "nodate"]);
        assert_eq!(l[0].accent, None);
        assert_eq!(l[0].hud_style, Some(HudStyle::Line));
        assert_eq!(l[1].enabled_modules, 1);
        assert_eq!(l[2].name, "noname");
        assert!(list(&d.path().join("missing")).is_empty());
    }

    #[test]
    fn copy_and_delete_stay_inside() {
        let a = TempDir::new("cfg-a");
        let b = TempDir::new("cfg-b");
        let id = import_code(a.path(), VECTOR, 5).unwrap();
        assert_eq!(copy(a.path(), &id, b.path()).unwrap(), "vecher-pvp");
        assert_eq!(copy(a.path(), &id, b.path()).unwrap(), "vecher-pvp-2");
        assert_eq!(list(b.path()).len(), 2);
        for bad in ["../x", "", "A", "phase-pvp", "a/b", "x.json"] {
            assert!(delete(b.path(), bad).is_err(), "{bad}");
            assert!(copy(a.path(), bad, b.path()).is_err(), "{bad}");
            assert!(export_code(a.path(), bad).is_err(), "{bad}");
        }
        delete(b.path(), "vecher-pvp").unwrap();
        delete(b.path(), "vecher-pvp").unwrap();
        assert_eq!(list(b.path()).len(), 1);
        assert!(copy(a.path(), "missing", b.path()).is_err());
    }

    #[test]
    fn import_limit() {
        let d = TempDir::new("cfg-limit");
        let dir = ensure_dir(d.path()).unwrap();
        for i in 0..MAX_CONFIGS {
            std::fs::write(dir.join(format!("c{i}.json")), r#"{"kind":"phase-config","name":"x"}"#).unwrap();
        }
        assert_eq!(tag(import_code(d.path(), VECTOR, 1).unwrap_err()), "limit");
    }
}
