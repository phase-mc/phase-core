//! Настройки лаунчера: `<appData>/settings.json`, валидация патчей, миграция с v0.1.

use crate::error::{ApiError, ApiResult};
use crate::net;
use anyhow::Result;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::path::Path;

pub const DEFAULT_RAM_MB: u32 = 4096;
pub const MIN_RAM_MB: u32 = 2048;
pub const RAM_STEP: u32 = 512;
pub const MAX_EXTRA_JVM_LEN: usize = 1000;

#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq, Eq, Default)]
#[serde(rename_all = "lowercase")]
pub enum Language {
    #[default]
    Ru,
    En,
}

#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq, Eq, Default)]
#[serde(rename_all = "lowercase")]
pub enum GcMode {
    #[default]
    G1,
    Zgc,
}

#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq, Eq, Default)]
#[serde(rename_all = "lowercase")]
pub enum Theme {
    #[default]
    Dark,
    Light,
}

#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq, Eq, Default)]
#[serde(rename_all = "lowercase")]
pub enum Accent {
    #[default]
    Sun,
    Ice,
    Mint,
    Coral,
    Bone,
}

/// Фон лаунчера: свои скриншоты или арт с луной.
#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq, Eq, Default)]
#[serde(rename_all = "lowercase")]
pub enum Backdrop {
    #[default]
    Screenshots,
    Moon,
}

#[derive(Serialize, Deserialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Account {
    pub nick: String,
    pub uuid: String,
    pub added_at: i64,
    /// Вход устарел: нужно войти ещё раз. По этому же полю узнаём запись нового формата.
    pub needs_login: bool,
}

/// Ник из версий до обязательной лицензии: играть с ним нельзя, но его прогресс можно перенести.
#[derive(Serialize, Deserialize, Debug, Clone, PartialEq)]
pub struct OldNick {
    pub nick: String,
    pub uuid: String,
}

#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct WindowSettings {
    pub width: u32,
    pub height: u32,
    pub fullscreen: bool,
}

impl Default for WindowSettings {
    fn default() -> Self {
        Self {
            width: 1280,
            height: 720,
            fullscreen: false,
        }
    }
}

#[derive(Serialize, Deserialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase", default)]
pub struct Settings {
    pub language: Language,
    /// Лицензии Minecraft; их токены — в диспетчере учётных данных Windows.
    pub accounts: Vec<Account>,
    pub old_nicks: Vec<OldNick>,
    /// UUID аккаунта; в прежних файлах здесь ник, `sanitize` переводит его в UUID.
    pub active_account: Option<String>,
    pub ram_mb: u32,
    pub gc: GcMode,
    pub extra_jvm_args: String,
    pub window: WindowSettings,
    pub minimize_on_launch: bool,
    /// Копировать миры перед обновлением модов.
    pub backup_worlds: bool,
    /// Память уже приведена к безопасному значению по умолчанию или выбрана пользователем.
    pub ram_reviewed: bool,
    pub theme: Theme,
    pub accent: Accent,
    pub backdrop: Backdrop,
}

impl Default for Settings {
    fn default() -> Self {
        Self {
            language: Language::Ru,
            accounts: Vec::new(),
            old_nicks: Vec::new(),
            active_account: None,
            ram_mb: DEFAULT_RAM_MB,
            gc: GcMode::G1,
            extra_jvm_args: String::new(),
            window: WindowSettings::default(),
            minimize_on_launch: true,
            backup_worlds: true,
            ram_reviewed: false,
            theme: Theme::Dark,
            accent: Accent::Sun,
            backdrop: Backdrop::Screenshots,
        }
    }
}

#[derive(Deserialize, Debug, Clone, Default)]
#[serde(rename_all = "camelCase")]
pub struct SettingsPatch {
    pub language: Option<Language>,
    pub ram_mb: Option<u32>,
    pub gc: Option<GcMode>,
    pub extra_jvm_args: Option<String>,
    pub window: Option<WindowSettings>,
    pub minimize_on_launch: Option<bool>,
    pub backup_worlds: Option<bool>,
    pub theme: Option<Theme>,
    pub accent: Option<Accent>,
    pub backdrop: Option<Backdrop>,
}

/// Скин из настроек v0.1, который нужно перенести в библиотеку.
#[derive(Debug, Clone, PartialEq)]
pub enum LegacySkin {
    Mojang { nick: String, slim: bool },
    File { path: String, slim: bool },
}

pub fn valid_nick(nick: &str) -> bool {
    (3..=16).contains(&nick.len())
        && nick.chars().all(|c| c.is_ascii_alphanumeric() || c == '_')
}

/// UUID в записи игры: строчные шестнадцатеричные цифры с дефисами. Он попадает в имена файлов.
pub fn is_uuid(id: &str) -> bool {
    id.len() == 36
        && id.bytes().enumerate().all(|(i, b)| match i {
            8 | 13 | 18 | 23 => b == b'-',
            _ => matches!(b, b'0'..=b'9' | b'a'..=b'f'),
        })
}

/// UUID прежнего ника, как его считала игра: `UUID.nameUUIDFromBytes("OfflinePlayer:" + nick)`.
/// Нужен только файлам v0.1, где UUID не записан.
pub(crate) fn old_nick_uuid(nick: &str) -> String {
    let mut b = md5::compute(format!("OfflinePlayer:{nick}").as_bytes()).0;
    b[6] = (b[6] & 0x0f) | 0x30; // версия 3
    b[8] = (b[8] & 0x3f) | 0x80; // вариант RFC 4122
    let h = net::hex(&b);
    format!("{}-{}-{}-{}-{}", &h[0..8], &h[8..12], &h[12..16], &h[16..20], &h[20..32])
}

/// `min(total − 2048, 16384)`, шаг 512, не меньше 2048; при `total = 0` — 8192.
pub fn max_ram_mb(total_mb: u64) -> u32 {
    if total_mb == 0 {
        return 8192;
    }
    let v = total_mb.saturating_sub(2048).min(16384) as u32;
    (v / RAM_STEP * RAM_STEP).max(MIN_RAM_MB)
}

/// Память по умолчанию: 4 ГБ на ПК до 12 ГБ, иначе 6 ГБ — не больше.
/// Больший хип у G1 даёт длинные паузы сборки мусора и микрофризы.
pub fn safe_default_ram(total_mb: u64, max_ram: u32) -> u32 {
    let ram = if total_mb == 0 || total_mb <= 12288 { DEFAULT_RAM_MB } else { 6144 };
    normalize_ram(ram, max_ram)
}

/// Округление к шагу 512 в `[2048, max_ram]`.
pub fn normalize_ram(ram: u32, max_ram: u32) -> u32 {
    let rounded = (ram.saturating_add(RAM_STEP / 2)) / RAM_STEP * RAM_STEP;
    rounded.clamp(MIN_RAM_MB, max_ram.max(MIN_RAM_MB))
}

pub fn validate_extra_jvm(s: &str) -> ApiResult<()> {
    if s.chars().count() > MAX_EXTRA_JVM_LEN {
        return Err(ApiError::invalid_input("Слишком длинные аргументы JVM"));
    }
    if s.contains(['\n', '\r']) {
        return Err(ApiError::invalid_input("Аргументы JVM — одна строка"));
    }
    if s.chars().any(|c| c.is_control() && c != '\t') {
        return Err(ApiError::invalid_input("Недопустимые символы в аргументах JVM"));
    }
    for tok in s.split_whitespace() {
        let low = tok.to_ascii_lowercase();
        if low.starts_with("-xmx") || low.starts_with("-xms") {
            return Err(ApiError::invalid_input(
                "Объём памяти задаётся ползунком, -Xmx и -Xms не нужны",
            ));
        }
    }
    Ok(())
}

pub fn validate_window(w: &WindowSettings) -> ApiResult<()> {
    if !(640..=7680).contains(&w.width) || !(480..=4320).contains(&w.height) {
        return Err(ApiError::invalid_input("Размер окна вне допустимых границ"));
    }
    Ok(())
}

/// Проверяет весь патч и только потом применяет его.
pub fn apply_patch(s: &mut Settings, patch: SettingsPatch, max_ram: u32) -> ApiResult<()> {
    if let Some(extra) = &patch.extra_jvm_args {
        validate_extra_jvm(extra)?;
    }
    if let Some(w) = &patch.window {
        validate_window(w)?;
    }
    if let Some(v) = patch.language {
        s.language = v;
    }
    if let Some(v) = patch.ram_mb {
        s.ram_mb = normalize_ram(v, max_ram);
        s.ram_reviewed = true;
    }
    if let Some(v) = patch.gc {
        s.gc = v;
    }
    if let Some(v) = patch.extra_jvm_args {
        s.extra_jvm_args = v.trim().to_string();
    }
    if let Some(v) = patch.window {
        s.window = v;
    }
    if let Some(v) = patch.minimize_on_launch {
        s.minimize_on_launch = v;
    }
    if let Some(v) = patch.backup_worlds {
        s.backup_worlds = v;
    }
    if let Some(v) = patch.theme {
        s.theme = v;
    }
    if let Some(v) = patch.accent {
        s.accent = v;
    }
    if let Some(v) = patch.backdrop {
        s.backdrop = v;
    }
    Ok(())
}

/// Приводит загруженные настройки к допустимым значениям.
pub fn sanitize(s: &mut Settings, max_ram: u32) {
    s.ram_mb = normalize_ram(s.ram_mb, max_ram);
    if validate_extra_jvm(&s.extra_jvm_args).is_err() {
        s.extra_jvm_args.clear();
    }
    if validate_window(&s.window).is_err() {
        s.window = WindowSettings::default();
    }
    let active = s
        .active_account
        .as_ref()
        .and_then(|id| s.accounts.iter().find(|a| &a.uuid == id).or_else(|| s.accounts.iter().find(|a| &a.nick == id)))
        .or(s.accounts.first())
        .map(|a| a.uuid.clone());
    s.active_account = active;
}

/// Делит записи файла на лицензии и прежние ники. До обязательной лицензии запись ника была без
/// `kind` или с `kind: "offline"`, лицензии — с `kind: "microsoft"`; теперь `kind` не пишем, а
/// лицензию выдаёт поле `needsLogin`. Испорченная запись не мешает прочитать остальные.
/// Третье значение — были ли записи прежнего формата.
fn split_accounts(accounts: Option<Value>, old_nicks: Option<Value>) -> (Vec<Account>, Vec<OldNick>, bool) {
    let items = |v: Option<Value>| match v {
        Some(Value::Array(a)) => a,
        _ => Vec::new(),
    };
    let text = |v: &Value, k: &str| v.get(k).and_then(Value::as_str).unwrap_or_default().to_string();
    let (mut licensed, mut old, mut converted) = (Vec::<Account>::new(), Vec::<OldNick>::new(), false);
    let mut keep_old = |nick: String, uuid: String| {
        // Испорченный UUID восстанавливаем из ника: иначе прогресс стал бы недоступен.
        let uuid = if is_uuid(&uuid) { uuid } else { old_nick_uuid(&nick) };
        if valid_nick(&nick) && old.iter().all(|o| o.uuid != uuid) {
            old.push(OldNick { nick, uuid });
        }
    };
    for v in items(old_nicks) {
        keep_old(text(&v, "nick"), text(&v, "uuid"));
    }
    for v in items(accounts) {
        let (nick, uuid) = (text(&v, "nick"), text(&v, "uuid"));
        let needs_login = v.get("needsLogin").and_then(Value::as_bool);
        converted |= needs_login.is_none();
        let license = match v.get("kind").and_then(Value::as_str) {
            Some(kind) => kind == "microsoft",
            None => needs_login.is_some(),
        };
        if !license {
            keep_old(nick, uuid);
        } else if !nick.is_empty() && is_uuid(&uuid) && licensed.iter().all(|a| a.uuid != uuid) {
            licensed.push(Account {
                nick,
                uuid,
                added_at: v.get("addedAt").and_then(Value::as_i64).unwrap_or(0),
                needs_login: needs_login.unwrap_or(false),
            });
        }
    }
    (licensed, old, converted)
}

/// Разбирает settings.json любой прошлой версии. Второе значение — скин из v0.1, третье — формат
/// был прежним и файл нужно переписать.
pub fn migrate_value(v: &Value) -> (Settings, Option<LegacySkin>, bool) {
    let Some(obj) = v.as_object() else {
        return (Settings::default(), None, false);
    };
    if obj.contains_key("accounts") || !(obj.contains_key("nick") || obj.contains_key("skinMode")) {
        let mut rest = obj.clone();
        let (accounts, old_nicks, converted) = split_accounts(rest.remove("accounts"), rest.remove("oldNicks"));
        let s = serde_json::from_value::<Settings>(Value::Object(rest)).unwrap_or_default();
        return (Settings { accounts, old_nicks, ..s }, None, converted);
    }
    let mut s = Settings::default();
    let get_str = |k: &str| obj.get(k).and_then(Value::as_str).unwrap_or("").trim().to_string();
    let nick = get_str("nick");
    if valid_nick(&nick) {
        s.old_nicks.push(OldNick { uuid: old_nick_uuid(&nick), nick: nick.clone() });
    }
    if let Some(ram) = obj.get("ramMb").and_then(Value::as_u64) {
        s.ram_mb = ram.min(u32::MAX as u64) as u32;
    }
    let slim = obj.get("slim").and_then(Value::as_bool).unwrap_or(false);
    let legacy = match obj.get("skinMode").and_then(Value::as_str) {
        Some("file") => {
            let path = get_str("skinFilePath");
            (!path.is_empty()).then_some(LegacySkin::File { path, slim })
        }
        Some("mojang") | None => {
            let custom = obj.get("skinNickCustom").and_then(Value::as_bool).unwrap_or(false);
            let skin_nick = get_str("skinNick");
            let n = if custom && !skin_nick.is_empty() { skin_nick } else { nick };
            valid_nick(&n).then_some(LegacySkin::Mojang { nick: n, slim })
        }
        _ => None,
    };
    (s, legacy, true)
}

pub struct Loaded {
    pub settings: Settings,
    pub legacy_skin: Option<LegacySkin>,
    /// Файл был в прежнем формате и требует перезаписи.
    pub migrated: bool,
}

/// `safe_ram` — память по умолчанию для этого ПК (`safe_default_ram`).
pub fn load(path: &Path, max_ram: u32, safe_ram: u32) -> Loaded {
    let value = std::fs::read_to_string(path)
        .ok()
        .and_then(|t| serde_json::from_str::<Value>(&t).ok());
    let Some(value) = value else {
        let settings = Settings {
            ram_mb: safe_ram,
            ram_reviewed: true,
            ..Settings::default()
        };
        return Loaded {
            settings,
            legacy_skin: None,
            migrated: false,
        };
    };
    let (mut settings, legacy_skin, mut migrated) = migrate_value(&value);
    sanitize(&mut settings, max_ram);
    // Один раз снижаем завышенную память из старых версий; дальше решает пользователь.
    if !settings.ram_reviewed {
        settings.ram_mb = settings.ram_mb.min(safe_ram);
        settings.ram_reviewed = true;
        migrated = true;
    }
    Loaded {
        settings,
        legacy_skin,
        migrated,
    }
}

pub fn save(path: &Path, s: &Settings) -> Result<()> {
    let text = serde_json::to_string_pretty(s)?;
    net::write_atomic(path, text.as_bytes())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::util::TempDir;

    #[test]
    fn defaults_match_contract() {
        let s = Settings::default();
        assert_eq!(s.language, Language::Ru);
        assert_eq!(s.ram_mb, 4096);
        assert_eq!(s.gc, GcMode::G1);
        assert_eq!(s.window, WindowSettings { width: 1280, height: 720, fullscreen: false });
        assert!(s.minimize_on_launch);
        let v = serde_json::to_value(&s).unwrap();
        assert_eq!(v["activeAccount"], Value::Null);
        assert_eq!(v["minimizeOnLaunch"], true);
        assert_eq!(v["extraJvmArgs"], "");
        let partial: Settings = serde_json::from_str(r#"{"language":"en"}"#).unwrap();
        assert_eq!(partial.language, Language::En);
        assert_eq!(partial.ram_mb, 4096);
    }

    #[test]
    fn ram_rules() {
        assert_eq!(max_ram_mb(0), 8192);
        assert_eq!(max_ram_mb(8192), 6144);
        assert_eq!(max_ram_mb(65536), 16384);
        assert_eq!(max_ram_mb(3000), 2048);
        assert_eq!(max_ram_mb(10000), 7680);
        assert_eq!(normalize_ram(4000, 8192), 4096);
        assert_eq!(normalize_ram(100, 8192), 2048);
        assert_eq!(normalize_ram(99999, 8192), 8192);
        assert_eq!(normalize_ram(4352, 8192), 4608);
    }

    #[test]
    fn look_settings_defaults_and_patch() {
        let s = Settings::default();
        assert_eq!((s.theme, s.accent, s.backdrop), (Theme::Dark, Accent::Sun, Backdrop::Screenshots));
        let v = serde_json::to_value(&s).unwrap();
        assert_eq!((v["theme"].as_str(), v["accent"].as_str(), v["backdrop"].as_str()), (Some("dark"), Some("sun"), Some("screenshots")));
        // старый settings.json без новых полей
        let old: Settings = serde_json::from_str(r#"{"language":"en","ramMb":4096}"#).unwrap();
        assert_eq!((old.theme, old.accent, old.backdrop), (Theme::Dark, Accent::Sun, Backdrop::Screenshots));
        let patch: SettingsPatch =
            serde_json::from_str(r#"{"theme":"light","accent":"coral","backdrop":"moon"}"#).unwrap();
        let mut s = Settings::default();
        apply_patch(&mut s, patch, 8192).unwrap();
        assert_eq!((s.theme, s.accent, s.backdrop), (Theme::Light, Accent::Coral, Backdrop::Moon));
        for bad in [r#"{"theme":"red"}"#, r#"{"accent":"neon"}"#, r#"{"backdrop":"x"}"#] {
            assert!(serde_json::from_str::<SettingsPatch>(bad).is_err(), "{bad}");
        }
    }

    #[test]
    fn patch_validation() {
        let mut s = Settings::default();
        let bad_cases = [
            SettingsPatch { extra_jvm_args: Some("-Xmx9G".into()), ..Default::default() },
            SettingsPatch { extra_jvm_args: Some("-XX:+Foo -Xms1G".into()), ..Default::default() },
            SettingsPatch { extra_jvm_args: Some("a\nb".into()), ..Default::default() },
            SettingsPatch { extra_jvm_args: Some("x".repeat(1001)), ..Default::default() },
            SettingsPatch {
                window: Some(WindowSettings { width: 100, height: 700, fullscreen: false }),
                ..Default::default()
            },
        ];
        for p in bad_cases {
            let err = apply_patch(&mut s, p, 8192).unwrap_err();
            assert_eq!(err.code, crate::error::ErrorCode::InvalidInput);
        }
        assert_eq!(s, Settings::default());

        // Неудачный патч не применяется частично.
        let p = SettingsPatch {
            ram_mb: Some(6144),
            extra_jvm_args: Some("-Xmx1G".into()),
            ..Default::default()
        };
        assert!(apply_patch(&mut s, p, 8192).is_err());
        assert_eq!(s.ram_mb, 4096);

        let ok = SettingsPatch {
            ram_mb: Some(5000),
            gc: Some(GcMode::Zgc),
            extra_jvm_args: Some("  -XX:+UseStringDeduplication ".into()),
            window: Some(WindowSettings { width: 1920, height: 1080, fullscreen: true }),
            minimize_on_launch: Some(false),
            backup_worlds: Some(false),
            language: Some(Language::En),
            ..Default::default()
        };
        apply_patch(&mut s, ok, 8192).unwrap();
        assert_eq!(s.ram_mb, 5120);
        assert_eq!(s.gc, GcMode::Zgc);
        assert_eq!(s.extra_jvm_args, "-XX:+UseStringDeduplication");
        assert!(s.window.fullscreen && !s.minimize_on_launch && !s.backup_worlds && s.language == Language::En);
    }

    #[test]
    fn migrates_v01_with_mojang_skin() {
        let v: Value = serde_json::from_str(
            r#"{"nick":"Steve_1","skinMode":"mojang","skinNick":"Notch","skinNickCustom":true,
                "skinFilePath":"","slim":true,"ramMb":6144}"#,
        )
        .unwrap();
        let (s, skin, migrated) = migrate_value(&v);
        assert!(migrated && s.accounts.is_empty() && s.active_account.is_none());
        assert_eq!(s.old_nicks, [OldNick { nick: "Steve_1".into(), uuid: old_nick_uuid("Steve_1") }]);
        assert_eq!(s.ram_mb, 6144);
        assert_eq!(skin, Some(LegacySkin::Mojang { nick: "Notch".into(), slim: true }));
    }

    #[test]
    fn migrates_v01_file_skin_and_ignores_garbage() {
        let v: Value = serde_json::from_str(
            r#"{"nick":"Alex","skinMode":"file","skinFilePath":"C:\\s\\me.png","slim":false}"#,
        )
        .unwrap();
        let (_, skin, _) = migrate_value(&v);
        assert_eq!(skin, Some(LegacySkin::File { path: "C:\\s\\me.png".into(), slim: false }));
        let (s, skin, _) = migrate_value(&serde_json::json!({"nick":"a b"}));
        assert!(s.accounts.is_empty() && s.old_nicks.is_empty() && s.active_account.is_none());
        assert!(skin.is_none());
        let (s, skin, _) = migrate_value(&serde_json::json!([1, 2]));
        assert_eq!(s, Settings::default());
        assert!(skin.is_none());
    }

    #[test]
    fn old_uuid_matches_java() {
        assert_eq!(old_nick_uuid("Notch"), NOTCH);
        let u = old_nick_uuid("Steve");
        assert!(is_uuid(&u) && &u[14..15] == "3" && matches!(&u[19..20], "8" | "9" | "a" | "b"));
        for bad in ["", "u1", "../../../../../../../../../../../../x", "B50AD385-829D-3141-A216-7E7D7539BA7F", "b50ad385829d3141a2167e7d7539ba7f"] {
            assert!(!is_uuid(bad), "{bad}");
        }
    }

    const NOTCH: &str = "b50ad385-829d-3141-a216-7e7d7539ba7f";
    const LICENSE: &str = "069a79f4-44e9-4726-a5be-fca90e38aaf5";

    /// Файл на диске → чтение лаунчером → запись → повторное чтение.
    fn read_twice(text: &str) -> Settings {
        let dir = TempDir::new("settings-old");
        let file = dir.path().join("settings.json");
        std::fs::write(&file, text).unwrap();
        let first = load(&file, 8192, 4096);
        assert!(first.migrated, "прежний формат переписывается");
        save(&file, &first.settings).unwrap();
        let second = load(&file, 8192, 4096);
        assert!(!second.migrated, "новый формат второй раз не переводится");
        assert_eq!(second.settings, first.settings, "повторное чтение ничего не меняет");
        first.settings
    }

    /// Файл v0.2–v0.12: записи без `kind`, активный — по нику.
    #[test]
    fn v02_nicks_move_aside_and_the_rest_stays() {
        let s = read_twice(
            r#"{"language":"en","accounts":[{"nick":"Notch","uuid":"b50ad385-829d-3141-a216-7e7d7539ba7f","addedAt":5},
                {"nick":"bad nick","uuid":"x","addedAt":1}],"activeAccount":"Notch","ramMb":99999,"gc":"zgc",
                "extraJvmArgs":"-XX:+Foo","window":{"width":1920,"height":1080,"fullscreen":true},
                "minimizeOnLaunch":false,"ramReviewed":true,"theme":"light","accent":"mint","backdrop":"moon"}"#,
        );
        assert_eq!(s.old_nicks, [OldNick { nick: "Notch".into(), uuid: NOTCH.into() }]);
        assert!(s.accounts.is_empty() && s.active_account.is_none());
        assert_eq!((s.language, s.ram_mb, s.gc, s.extra_jvm_args.as_str()), (Language::En, 8192, GcMode::Zgc, "-XX:+Foo"));
        assert!(s.window.fullscreen && !s.minimize_on_launch);
        assert_eq!((s.theme, s.accent, s.backdrop), (Theme::Light, Accent::Mint, Backdrop::Moon));
    }

    /// Файл 0.15.0: ники и лицензия рядом, активный — по UUID.
    #[test]
    fn v015_license_stays_and_nicks_move_aside() {
        let file = |active: &str| {
            format!(
                r#"{{"accounts":[{{"nick":"Notch","uuid":"{NOTCH}","addedAt":5,"kind":"offline"}},
                {{"nick":"Notch","uuid":"{LICENSE}","addedAt":6,"kind":"microsoft"}}],"activeAccount":{active},
                "ramMb":4096,"ramReviewed":true,"backupWorlds":false}}"#
            )
        };
        // Активным был ник, лицензия или ник по имени, как в старых файлах.
        for active in [format!("\"{NOTCH}\""), format!("\"{LICENSE}\""), "\"Notch\"".into(), "null".into()] {
            let s = read_twice(&file(&active));
            assert_eq!(s.accounts, [Account { nick: "Notch".into(), uuid: LICENSE.into(), added_at: 6, needs_login: false }]);
            assert_eq!(s.old_nicks, [OldNick { nick: "Notch".into(), uuid: NOTCH.into() }]);
            assert_eq!(s.active_account.as_deref(), Some(LICENSE), "{active}");
            assert!(!s.backup_worlds);
        }
    }

    #[test]
    fn broken_records_do_not_reset_the_settings() {
        let s = read_twice(
            r#"{"language":"en","accounts":[7,{"nick":"Steve"},{"nick":"Alex","uuid":"../../x","kind":"microsoft"},
                {"nick":"Alex","uuid":"069a79f4-44e9-4726-a5be-fca90e38aaf5","kind":"robot"}],
                "oldNicks":[{"nick":"Notch","uuid":"b50ad385-829d-3141-a216-7e7d7539ba7f"},{"nick":"Notch","uuid":"../x"},null],
                "ramReviewed":true}"#,
        );
        assert_eq!(s.language, Language::En);
        assert!(s.accounts.is_empty(), "лицензия без настоящего UUID не нужна: войти всё равно надо заново");
        let nicks: Vec<_> = s.old_nicks.iter().map(|o| (o.nick.as_str(), o.uuid.as_str())).collect();
        assert_eq!(nicks, [("Notch", NOTCH), ("Steve", old_nick_uuid("Steve").as_str()), ("Alex", LICENSE)]);
    }

    #[test]
    fn new_format_keeps_accounts_and_expired_sign_ins() {
        let dir = TempDir::new("settings");
        let file = dir.path().join("settings.json");
        let account = |uuid: &str, needs_login| Account { nick: "Notch".into(), uuid: uuid.into(), added_at: 5, needs_login };
        let mut s = Settings {
            accounts: vec![account(LICENSE, true), account("169a79f4-44e9-4726-a5be-fca90e38aaf5", false)],
            old_nicks: vec![OldNick { nick: "Notch".into(), uuid: NOTCH.into() }],
            active_account: Some("ghost".into()),
            ram_reviewed: true,
            ..Settings::default()
        };
        save(&file, &s).unwrap();
        let loaded = load(&file, 8192, 4096);
        assert!(!loaded.migrated && loaded.legacy_skin.is_none());
        s.active_account = Some(LICENSE.into());
        assert_eq!(loaded.settings, s);
        let v = serde_json::to_value(&s).unwrap();
        assert_eq!(v["accounts"][0], serde_json::json!({"nick":"Notch","uuid":LICENSE,"addedAt":5,"needsLogin":true}));
        assert_eq!(v["oldNicks"][0], serde_json::json!({"nick":"Notch","uuid":NOTCH}));
    }

    #[test]
    fn safe_ram_default_and_one_time_cap() {
        assert_eq!(safe_default_ram(0, 8192), 4096);
        assert_eq!(safe_default_ram(8192, 6144), 4096);
        assert_eq!(safe_default_ram(16384, 14336), 6144);
        assert_eq!(safe_default_ram(65536, 16384), 6144);
        assert_eq!(safe_default_ram(4096, 2048), 2048);

        let dir = TempDir::new("settings-ram");
        let file = dir.path().join("settings.json");
        let fresh = load(&file, 14336, 6144);
        assert_eq!(fresh.settings.ram_mb, 6144);
        assert!(fresh.settings.ram_reviewed);

        // Старый файл без отметки: 13.5 ГБ снижаются до безопасных 6 ГБ и файл перезаписывается.
        std::fs::write(&file, r#"{"accounts":[],"ramMb":13824}"#).unwrap();
        let old = load(&file, 14336, 6144);
        assert!(old.migrated);
        assert_eq!(old.settings.ram_mb, 6144);
        assert!(old.settings.ram_reviewed);

        // Выбор пользователя после отметки не трогаем.
        let mut s = old.settings;
        apply_patch(&mut s, SettingsPatch { ram_mb: Some(12288), ..Default::default() }, 14336).unwrap();
        save(&file, &s).unwrap();
        let kept = load(&file, 14336, 6144);
        assert!(!kept.migrated);
        assert_eq!(kept.settings.ram_mb, 12288);
    }

    #[test]
    fn nick_validation() {
        assert!(valid_nick("Notch"));
        assert!(valid_nick("a_1"));
        assert!(!valid_nick("ab"));
        assert!(!valid_nick("abcdefghijklmnopq"));
        assert!(!valid_nick("bad nick"));
        assert!(!valid_nick("ник"));
    }
}
