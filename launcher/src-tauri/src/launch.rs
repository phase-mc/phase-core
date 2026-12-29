//! Оффлайн-запуск: аргументы JVM/игры из version json, старт процесса.

use crate::error::{ApiError, ApiResult};
use crate::jvm;
use crate::mc::{rules_allow, ArgValue, Argument, Features, OsInfo, VersionJson};
use anyhow::{Context, Result};
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::path::{Path, PathBuf};

pub const LAUNCHER_NAME: &str = "phase-core";
pub const LAUNCHER_VERSION: &str = env!("CARGO_PKG_VERSION");

// Без Debug: внутри бывает токен игры.
#[derive(Clone)]
pub struct LaunchContext {
    pub nick: String,
    pub uuid: String,
    /// Токен игры лицензионного аккаунта; `None` — оффлайн.
    pub access_token: Option<String>,
    /// `-Xmx`, GC и пользовательские аргументы (см. `jvm::jvm_args`).
    pub jvm_args: Vec<String>,
    /// Размер окна игры; включает фичу `has_custom_resolution`.
    pub resolution: Option<(u32, u32)>,
    pub game_dir: PathBuf,
    pub assets_root: PathBuf,
    pub assets_index_name: String,
    pub natives_dir: PathBuf,
    pub libraries_dir: PathBuf,
    pub classpath: Vec<PathBuf>,
    /// Готовые аргументы быстрого входа (`quick_play_args`).
    pub quick_play: Vec<String>,
}

#[derive(Deserialize, Serialize, Debug, Clone, Copy, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum QuickKind {
    World,
    Server,
}

/// Быстрый вход в мир или на сервер при запуске.
#[derive(Deserialize, Serialize, Debug, Clone, PartialEq, Eq)]
pub struct QuickPlay {
    pub kind: QuickKind,
    pub target: String,
}

/// `host[:port]`: только `[A-Za-z0-9.-]`, порт 1–65535, длина до 255.
pub fn valid_server_address(addr: &str) -> bool {
    if addr.is_empty() || addr.len() > 255 {
        return false;
    }
    let (host, port) = match addr.split_once(':') {
        Some((h, p)) => (h, Some(p)),
        None => (addr, None),
    };
    if host.is_empty() || host.starts_with('-') || !host.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'.' || b == b'-') {
        return false;
    }
    match port {
        None => true,
        Some(p) => {
            !p.is_empty()
                && p.len() <= 5
                && p.bytes().all(|b| b.is_ascii_digit())
                && p.parse::<u32>().map(|n| (1..=65535).contains(&n)).unwrap_or(false)
        }
    }
}

/// Проверяет цель и собирает `--quickPlaySingleplayer <папка>` / `--quickPlayMultiplayer <адрес>`.
pub fn quick_play_args(quick: &QuickPlay, game_dir: &Path) -> ApiResult<Vec<String>> {
    match quick.kind {
        QuickKind::World => {
            let folder = quick.target.as_str();
            // Папка с «-» в начале ушла бы в разбор аргументов игры как ключ — такие не запускаем напрямую.
            if !crate::paths::is_safe_file_name(folder) || folder.starts_with('-') {
                return Err(ApiError::invalid_input("Недопустимое имя мира"));
            }
            let dir = game_dir.join("saves").join(folder);
            let is_dir = std::fs::symlink_metadata(&dir).map(|m| m.is_dir()).unwrap_or(false);
            if !is_dir {
                return Err(ApiError::not_found("Мир не найден"));
            }
            Ok(vec!["--quickPlaySingleplayer".into(), folder.to_string()])
        }
        QuickKind::Server => {
            if !valid_server_address(&quick.target) {
                return Err(ApiError::invalid_input("Недопустимый адрес сервера"));
            }
            Ok(vec!["--quickPlayMultiplayer".into(), quick.target.clone()])
        }
    }
}

// Без Debug: внутри бывает токен игры.
#[derive(Clone, PartialEq)]
pub struct LaunchArgs {
    pub jvm: Vec<String>,
    pub main_class: String,
    pub game: Vec<String>,
}

impl LaunchArgs {
    pub fn all(&self) -> Vec<String> {
        let mut v = self.jvm.clone();
        v.push(self.main_class.clone());
        v.extend(self.game.iter().cloned());
        v
    }
}

fn substitute(arg: &str, vars: &HashMap<&str, String>) -> String {
    let mut out = arg.to_string();
    for (k, v) in vars {
        let key = format!("${{{k}}}");
        if out.contains(&key) {
            out = out.replace(&key, v);
        }
    }
    out
}

fn expand(args: &[Argument], os: &OsInfo, feats: &Features) -> Vec<String> {
    let mut out = Vec::new();
    for a in args {
        match a {
            Argument::Plain(s) => out.push(s.clone()),
            Argument::Ruled { rules, value } => {
                if rules_allow(rules, os, feats) {
                    match value {
                        ArgValue::One(s) => out.push(s.clone()),
                        ArgValue::Many(v) => out.extend(v.iter().cloned()),
                    }
                }
            }
        }
    }
    out
}

/// Убирает пары `--опция ""` (например, пустые clientId/xuid в оффлайне).
fn drop_empty_options(args: Vec<String>) -> Vec<String> {
    let mut out = Vec::with_capacity(args.len());
    let mut i = 0;
    while i < args.len() {
        if args[i].starts_with("--") && args.get(i + 1).map(|v| v.is_empty()).unwrap_or(false) {
            i += 2;
            continue;
        }
        out.push(args[i].clone());
        i += 1;
    }
    out
}

/// 1.16.5 с оффлайн-ником: authlib получает отказ сервиса Mojang на пустой токен и гасит в меню
/// «Сетевую игру». Адрес-заглушка (`.invalid` не существует) превращает отказ в «нет связи»,
/// и сетевая игра остаётся доступной. Только для оффлайн-ников: вход на серверы с проверкой
/// с этими адресами не работает.
pub fn offline_api_args(mc: &str) -> Vec<String> {
    if mc != "1.16.5" {
        return Vec::new();
    }
    ["auth", "account", "session", "services"]
        .map(|host| format!("-Dminecraft.api.{host}.host=https://offline.invalid"))
        .into()
}

pub fn build_args(v: &VersionJson, ctx: &LaunchContext, os: &OsInfo) -> LaunchArgs {
    let sep = os.classpath_separator();
    let classpath = ctx
        .classpath
        .iter()
        .map(|p| p.to_string_lossy().to_string())
        .collect::<Vec<_>>()
        .join(sep);
    let path = |p: &Path| p.to_string_lossy().to_string();
    let vars: HashMap<&str, String> = HashMap::from([
        ("auth_player_name", ctx.nick.clone()),
        ("auth_uuid", ctx.uuid.clone()),
        ("auth_access_token", ctx.access_token.clone().unwrap_or_else(|| "0".to_string())),
        ("auth_xuid", String::new()),
        ("clientid", String::new()),
        ("user_type", if ctx.access_token.is_some() { "msa" } else { "legacy" }.to_string()),
        ("user_properties", "{}".to_string()),
        ("version_name", v.id.clone()),
        ("version_type", v.kind.clone().unwrap_or_else(|| "release".into())),
        ("game_directory", path(&ctx.game_dir)),
        ("assets_root", path(&ctx.assets_root)),
        ("game_assets", path(&ctx.assets_root)),
        ("assets_index_name", ctx.assets_index_name.clone()),
        ("natives_directory", path(&ctx.natives_dir)),
        ("library_directory", path(&ctx.libraries_dir)),
        ("classpath_separator", sep.to_string()),
        ("classpath", classpath),
        ("launcher_name", LAUNCHER_NAME.to_string()),
        ("launcher_version", LAUNCHER_VERSION.to_string()),
        ("resolution_width", ctx.resolution.map(|r| r.0.to_string()).unwrap_or_default()),
        ("resolution_height", ctx.resolution.map(|r| r.1.to_string()).unwrap_or_default()),
    ]);
    let feats = jvm::game_features(ctx.resolution);

    let mut jvm = ctx.jvm_args.clone();
    let (raw_jvm, raw_game) = match &v.arguments {
        Some(a) => (expand(&a.jvm, os, &feats), expand(&a.game, os, &feats)),
        None => (
            vec![
                "-Djava.library.path=${natives_directory}".into(),
                "-cp".into(),
                "${classpath}".into(),
            ],
            v.minecraft_arguments
                .as_deref()
                .unwrap_or_default()
                .split_whitespace()
                .map(String::from)
                .collect(),
        ),
    };
    jvm.extend(raw_jvm.iter().map(|a| substitute(a, &vars)));
    let mut game = drop_empty_options(raw_game.iter().map(|a| substitute(a, &vars)).collect());
    game.extend(ctx.quick_play.iter().cloned());
    LaunchArgs {
        jvm,
        main_class: v.main_class.clone(),
        game,
    }
}

/// Запускает игру без консольного окна; stdout и stderr — каналы.
pub fn spawn(java: &Path, args: &LaunchArgs, game_dir: &Path) -> Result<std::process::Child> {
    std::fs::create_dir_all(game_dir)?;
    let mut cmd = std::process::Command::new(java);
    cmd.args(args.all())
        .current_dir(game_dir)
        .stdin(std::process::Stdio::null())
        .stdout(std::process::Stdio::piped())
        .stderr(std::process::Stdio::piped());
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        cmd.creation_flags(CREATE_NO_WINDOW);
    }
    cmd.spawn().context("Не удалось запустить Java")
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::accounts::offline_uuid;
    use crate::mc::{merge_profiles, resolve_libraries};
    use crate::settings::GcMode;

    fn ctx() -> LaunchContext {
        LaunchContext {
            nick: "Tester".into(),
            uuid: offline_uuid("Tester"),
            access_token: None,
            jvm_args: jvm::jvm_args(21, 4096, GcMode::G1, "-Dcustom=1"),
            resolution: None,
            game_dir: PathBuf::from("/data/game"),
            assets_root: PathBuf::from("/data/assets"),
            assets_index_name: "17".into(),
            natives_dir: PathBuf::from("/data/natives"),
            libraries_dir: PathBuf::from("/data/libraries"),
            classpath: vec![PathBuf::from("/l/a.jar"), PathBuf::from("/l/b.jar")],
            quick_play: Vec::new(),
        }
    }

    fn os(name: &str) -> OsInfo {
        OsInfo {
            name: name.into(),
            arch: "x86_64".into(),
            version: String::new(),
        }
    }

    #[test]
    fn builds_args_from_fixture() {
        let vanilla: VersionJson =
            serde_json::from_str(include_str!("../tests/fixtures/version.json")).unwrap();
        let fabric: VersionJson =
            serde_json::from_str(include_str!("../tests/fixtures/fabric.json")).unwrap();
        let v = merge_profiles(vanilla, fabric);
        let args = build_args(&v, &ctx(), &os("windows"));

        assert_eq!(args.jvm[0], "-Xmx4096M");
        assert_eq!(args.jvm[1], "-Xms4096M");
        assert!(args.jvm.contains(&"-XX:+UseG1GC".to_string()));
        assert!(args.jvm.contains(&"-Dcustom=1".to_string()));
        assert!(args.jvm.iter().any(|a| a.starts_with("-XX:HeapDumpPath=")));
        assert!(!args.jvm.iter().any(|a| a == "-XstartOnFirstThread"));
        assert!(!args.jvm.iter().any(|a| a == "-Xss1M"));
        assert!(args.jvm.contains(&"-Djava.library.path=/data/natives".to_string()));
        assert!(args.jvm.contains(&"-Dminecraft.launcher.brand=phase-core".to_string()));
        assert!(args.jvm.contains(&"-DFabricMcEmu= net.minecraft.client.main.Main ".to_string()));
        let cp = args.jvm.iter().position(|a| a == "-cp").unwrap();
        assert_eq!(args.jvm[cp + 1], "/l/a.jar;/l/b.jar");
        assert_eq!(args.main_class, "net.fabricmc.loader.impl.launch.knot.KnotClient");

        let g = &args.game;
        let val = |opt: &str| g[g.iter().position(|a| a == opt).unwrap() + 1].clone();
        assert_eq!(val("--username"), "Tester");
        assert_eq!(val("--uuid"), offline_uuid("Tester"));
        assert_eq!(val("--accessToken"), "0");
        assert_eq!(offline_api_args("1.16.5").len(), 4);
        assert!(offline_api_args("1.17.1").is_empty() && offline_api_args("1.21.1").is_empty());
        assert_eq!(val("--userType"), "legacy");
        assert_eq!(val("--version"), "fabric-loader-0.16.5-1.21.1");
        assert_eq!(val("--gameDir"), "/data/game");
        assert_eq!(val("--assetsDir"), "/data/assets");
        assert_eq!(val("--assetIndex"), "17");
        assert!(!g.iter().any(|a| a == "--demo" || a == "--width" || a == "--quickPlayMultiplayer"));
        assert!(!g.iter().any(|a| a == "--clientId" || a == "--xuid"));
        assert!(!args.all().iter().any(|a| a.contains("${")));
    }

    #[test]
    fn resolution_adds_width_and_height() {
        let v: VersionJson =
            serde_json::from_str(include_str!("../tests/fixtures/version.json")).unwrap();
        let mut c = ctx();
        c.resolution = Some((1920, 1080));
        let args = build_args(&v, &c, &os("windows"));
        let g = &args.game;
        let val = |opt: &str| g[g.iter().position(|a| a == opt).unwrap() + 1].clone();
        assert_eq!(val("--width"), "1920");
        assert_eq!(val("--height"), "1080");
        assert!(!args.all().iter().any(|a| a.contains("${")));
    }

    #[test]
    fn os_rules_on_macos() {
        let v: VersionJson =
            serde_json::from_str(include_str!("../tests/fixtures/version.json")).unwrap();
        let args = build_args(&v, &ctx(), &os("osx"));
        assert!(args.jvm.iter().any(|a| a == "-XstartOnFirstThread"));
        assert!(!args.jvm.iter().any(|a| a.starts_with("-XX:HeapDumpPath=")));
        let cp = args.jvm.iter().position(|a| a == "-cp").unwrap();
        assert_eq!(args.jvm[cp + 1], "/l/a.jar:/l/b.jar");
        let libs = resolve_libraries(&v, &os("osx"));
        assert!(libs.classpath.iter().any(|l| l.path.contains("java-objc-bridge")));
    }

    #[test]
    fn quick_play_is_appended_to_game_args() {
        let v: VersionJson =
            serde_json::from_str(include_str!("../tests/fixtures/version.json")).unwrap();
        let mut c = ctx();
        c.quick_play = vec!["--quickPlayMultiplayer".into(), "play.example.com:25565".into()];
        let args = build_args(&v, &c, &os("windows"));
        let n = args.game.len();
        assert_eq!(args.game[n - 2], "--quickPlayMultiplayer");
        assert_eq!(args.game[n - 1], "play.example.com:25565");
    }

    #[test]
    fn server_address_validation() {
        for ok in ["a.b", "play.example.com", "mc-1.example.com:25565", "localhost:1", "1.2.3.4:65535", "x"] {
            assert!(valid_server_address(ok), "{ok}");
        }
        let long = "a".repeat(256);
        let max = "a".repeat(255);
        assert!(valid_server_address(&max));
        for bad in [
            "", ":25565", "a:", "a:0", "a:65536", "a:99999", "a:1:2", "a b", "a;b", "a\"b", "a/b", "-a.com", "a_b.com",
            "[::1]:25565", "a:-1", "a:+1", "ü.com", "a.com
", "a:123456", long.as_str(),
        ] {
            assert!(!valid_server_address(bad), "{bad}");
        }
    }

    #[test]
    fn quick_play_arguments() {
        let d = crate::util::TempDir::new("quick");
        std::fs::create_dir_all(d.path().join("saves").join("My World")).unwrap();
        std::fs::write(d.path().join("saves").join("file"), b"x").unwrap();
        std::fs::create_dir_all(d.path().join("saves").join("-demo")).unwrap();
        let q = |kind, target: &str| QuickPlay { kind, target: target.into() };
        assert_eq!(
            quick_play_args(&q(QuickKind::World, "My World"), d.path()).unwrap(),
            ["--quickPlaySingleplayer", "My World"]
        );
        assert_eq!(
            quick_play_args(&q(QuickKind::Server, "play.example.com:25566"), d.path()).unwrap(),
            ["--quickPlayMultiplayer", "play.example.com:25566"]
        );
        for bad in ["Nope", "..", "../x", "a/b", "file", "", "-demo"] {
            assert!(quick_play_args(&q(QuickKind::World, bad), d.path()).is_err(), "{bad}");
        }
        assert!(quick_play_args(&q(QuickKind::Server, "bad host"), d.path()).is_err());
        let parsed: QuickPlay = serde_json::from_str(r#"{"kind":"server","target":"a.b"}"#).unwrap();
        assert_eq!(parsed.kind, QuickKind::Server);
        assert!(serde_json::from_str::<QuickPlay>(r#"{"kind":"cmd","target":"a"}"#).is_err());
    }
}
