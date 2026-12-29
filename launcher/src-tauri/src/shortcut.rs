//! Ярлык на рабочем столе, запускающий профиль, мир или сервер, и разбор его аргументов.
//!
//! Из аргументов получается только намерение: игру запускает фронтенд, забрав его `launch_intent`.

use crate::error::{ApiError, ApiResult, ErrorCode};
use crate::launch::{self, QuickKind, QuickPlay};
use crate::paths::{is_safe_file_name, is_safe_id, Paths};
use crate::profiles::Profile;
use crate::state::lock;
use crate::versions;
use serde::Serialize;
use std::path::{Path, PathBuf};
use std::sync::Mutex;

/// Событие без данных: пришло новое намерение, его надо забрать `launch_intent`.
pub const EVENT: &str = "launch://intent";

const PLAY: &str = "--play";
const WORLD: &str = "--world";
const SERVER: &str = "--server";
/// Длиннее не бывает ни id профиля, ни папка мира, ни адрес сервера.
const MAX_ARG: usize = 255;
/// Длина имени ярлыка без `.lnk`, в символах.
const MAX_NAME: usize = 80;
const MAX_COPIES: u32 = 99;

#[derive(Serialize, Debug, Clone, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct LaunchIntent {
    pub profile_id: String,
    pub quick: Option<QuickPlay>,
}

#[derive(Serialize, Debug, Clone, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct ShortcutResult {
    pub file_name: String,
}

/// Намерение, которое фронтенд ещё не забрал. Новое заменяет прежнее.
#[derive(Default)]
pub struct IntentSlot(Mutex<Option<LaunchIntent>>);

impl IntentSlot {
    pub fn new(intent: Option<LaunchIntent>) -> Self {
        Self(Mutex::new(intent))
    }
    pub fn put(&self, intent: LaunchIntent) {
        *lock(&self.0) = Some(intent);
    }
    /// Отдаёт один раз и забывает.
    pub fn take(&self) -> Option<LaunchIntent> {
        lock(&self.0).take()
    }
}

/// Намерение из аргументов процесса (первый — путь к exe).
pub fn from_os_args(args: impl IntoIterator<Item = std::ffi::OsString>) -> Option<LaunchIntent> {
    let args: Vec<String> = args.into_iter().skip(1).map(|a| a.to_string_lossy().into_owned()).collect();
    parse(&args)
}

/// `--play <id> [--world <папка> | --server <адрес>]`. Незнакомые аргументы пропускаются;
/// повтор, пара без значения, обе цели сразу или недопустимое значение — намерения нет.
pub fn parse(args: &[String]) -> Option<LaunchIntent> {
    let (mut play, mut world, mut server) = (None, None, None);
    let mut it = args.iter();
    while let Some(arg) = it.next() {
        let slot = match arg.as_str() {
            PLAY => &mut play,
            WORLD => &mut world,
            SERVER => &mut server,
            _ => continue,
        };
        let value = it.next().filter(|v| v.len() <= MAX_ARG && !v.starts_with("--"))?;
        if slot.replace(value.clone()).is_some() {
            return None;
        }
    }
    let profile_id = play.filter(|id| is_safe_id(id))?;
    let quick = match (world, server) {
        (None, None) => None,
        (Some(target), None) if is_safe_file_name(&target) && !target.starts_with('-') => {
            Some(QuickPlay { kind: QuickKind::World, target })
        }
        (None, Some(target)) if launch::valid_server_address(&target) => {
            Some(QuickPlay { kind: QuickKind::Server, target })
        }
        _ => return None,
    };
    Some(LaunchIntent { profile_id, quick })
}

/// Те же проверки цели, что при запуске, и умеет ли версия прямой вход.
fn check_target(profile: &Profile, paths: &Paths, target: Option<&QuickPlay>) -> ApiResult<()> {
    let Some(quick) = target else {
        return Ok(());
    };
    let dir = paths
        .game_dir(&profile.id)
        .ok_or_else(|| ApiError::invalid_input("Некорректный id профиля"))?;
    launch::quick_play_args(quick, &dir)?;
    if !versions::has_quick_play(&profile.mc_version) {
        return Err(ApiError::invalid_input(format!(
            "Minecraft {} не умеет сразу входить в мир или на сервер: сделайте ярлык на профиль",
            profile.mc_version
        )));
    }
    Ok(())
}

/// Один аргумент по правилам `CommandLineToArgvW`.
fn quote(arg: &str) -> String {
    if !arg.is_empty() && !arg.contains([' ', '\t', '\n', '\x0B', '"']) {
        return arg.to_string();
    }
    let mut out = String::from('"');
    let mut slashes = 0;
    for c in arg.chars() {
        match c {
            '\\' => slashes += 1,
            // Косые перед кавычкой удваиваются, и ещё одна прячет саму кавычку.
            '"' => {
                out.extend(std::iter::repeat_n('\\', slashes * 2 + 1));
                out.push('"');
                slashes = 0;
            }
            _ => {
                out.extend(std::iter::repeat_n('\\', slashes));
                out.push(c);
                slashes = 0;
            }
        }
    }
    out.extend(std::iter::repeat_n('\\', slashes * 2));
    out.push('"');
    out
}

fn arguments(profile_id: &str, target: Option<&QuickPlay>) -> String {
    let mut args = vec![PLAY, profile_id];
    if let Some(q) = target {
        args.push(match q.kind {
            QuickKind::World => WORLD,
            QuickKind::Server => SERVER,
        });
        args.push(&q.target);
    }
    args.into_iter().map(quote).collect::<Vec<_>>().join(" ")
}

/// Имя, которое Windows примет как имя файла; может оказаться пустым.
fn clean_name(name: &str) -> String {
    let kept: String = name
        .chars()
        .filter(|c| !c.is_control() && !matches!(c, '<' | '>' | ':' | '"' | '/' | '\\' | '|' | '?' | '*'))
        .collect();
    let cut: String = kept.trim_start().chars().take(MAX_NAME).collect();
    let cut = cut.trim_end_matches(|c: char| c == '.' || c.is_whitespace());
    // Имя устройства занято и с расширением: `CON.lnk`, `nul.txt.lnk`.
    let stem = cut.split('.').next().unwrap_or_default().trim_end().to_ascii_uppercase();
    let numbered = stem
        .strip_prefix("COM")
        .or_else(|| stem.strip_prefix("LPT"))
        .is_some_and(|n| matches!(n, "0" | "1" | "2" | "3" | "4" | "5" | "6" | "7" | "8" | "9" | "¹" | "²" | "³"));
    if numbered || matches!(stem.as_str(), "CON" | "PRN" | "AUX" | "NUL" | "CONIN$" | "CONOUT$") {
        format!("_{cut}")
    } else {
        cut.to_string()
    }
}

fn shortcut_name(name: &str, profile_name: &str) -> String {
    [clean_name(name), clean_name(profile_name)]
        .into_iter()
        .find(|n| !n.is_empty())
        .unwrap_or_else(|| "Phase Core".to_string())
}

/// Занимает свободное имя пустым файлом, чтобы не переписать чужой ярлык: `имя`, `имя (2)`, …
fn reserve(dir: &Path, name: &str) -> ApiResult<PathBuf> {
    for n in 1..=MAX_COPIES {
        let file = match n {
            1 => format!("{name}.lnk"),
            _ => format!("{name} ({n}).lnk"),
        };
        let path = dir.join(file);
        match std::fs::File::options().write(true).create_new(true).open(&path) {
            Ok(_) => return Ok(path),
            Err(_) if path.symlink_metadata().is_ok() => continue,
            Err(e) => return Err(e.into()),
        }
    }
    Err(ApiError::new(ErrorCode::Io, "На рабочем столе слишком много ярлыков с этим именем"))
}

/// Проверяет профиль и цель и кладёт в `dir` ярлык на `exe`.
pub fn create(
    dir: &Path,
    exe: &Path,
    profile: &Profile,
    paths: &Paths,
    target: Option<&QuickPlay>,
    name: &str,
) -> ApiResult<ShortcutResult> {
    check_target(profile, paths, target)?;
    let path = reserve(dir, &shortcut_name(name, &profile.name))?;
    if let Err(e) = link::write(&path, exe, &arguments(&profile.id, target)) {
        let _ = std::fs::remove_file(&path);
        return Err(e);
    }
    let file_name = path.file_name().unwrap_or_default().to_string_lossy().into_owned();
    Ok(ShortcutResult { file_name })
}

#[cfg(windows)]
mod link {
    use crate::error::{ApiError, ApiResult, ErrorCode};
    use crate::shell::{wide, with_com};
    use std::path::Path;
    use windows::core::{Interface, PCWSTR};
    use windows::Win32::System::Com::{CoCreateInstance, IPersistFile, CLSCTX_INPROC_SERVER};
    use windows::Win32::UI::Shell::{IShellLinkW, ShellLink};

    pub fn write(path: &Path, exe: &Path, arguments: &str) -> ApiResult<()> {
        let target = wide(exe);
        let folder = wide(exe.parent().unwrap_or(exe));
        let arguments = wide(arguments);
        let file = wide(path);
        with_com(|| unsafe {
            let link: IShellLinkW = CoCreateInstance(&ShellLink, None, CLSCTX_INPROC_SERVER)?;
            link.SetPath(PCWSTR(target.as_ptr()))?;
            link.SetWorkingDirectory(PCWSTR(folder.as_ptr()))?;
            link.SetArguments(PCWSTR(arguments.as_ptr()))?;
            link.SetIconLocation(PCWSTR(target.as_ptr()), 0)?;
            link.cast::<IPersistFile>()?.Save(PCWSTR(file.as_ptr()), true)
        })
        .map_err(|e| ApiError::new(ErrorCode::Io, format!("Ярлык не создан: {e}")))
    }
}

#[cfg(not(windows))]
mod link {
    use crate::error::{ApiError, ApiResult};
    use std::path::Path;

    pub fn write(_: &Path, _: &Path, _: &str) -> ApiResult<()> {
        Err(ApiError::invalid_input("Ярлыки на рабочем столе в этой системе недоступны"))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::profiles::ProfilesState;
    use crate::settings::Language;
    use crate::util::TempDir;

    fn args(list: &[&str]) -> Vec<String> {
        list.iter().map(|s| s.to_string()).collect()
    }

    fn quick(kind: QuickKind, target: &str) -> QuickPlay {
        QuickPlay { kind, target: target.into() }
    }

    #[test]
    fn arguments_become_an_intent() {
        let intent = |q| Some(LaunchIntent { profile_id: "default".into(), quick: q });
        assert_eq!(parse(&args(&["--play", "default"])), intent(None));
        assert_eq!(
            parse(&args(&["--world", "My World", "--play", "default", "--unknown", "x"])),
            intent(Some(quick(QuickKind::World, "My World")))
        );
        assert_eq!(
            parse(&args(&["--play", "default", "--server", "a.b:25565"])),
            intent(Some(quick(QuickKind::Server, "a.b:25565")))
        );
        let long = "a".repeat(10_000);
        for bad in [
            &[][..],
            &["--play"],
            &["default"],
            &["--world", "w"],
            &["--play", "default", "--play", "default"],
            &["--play", "default", "--world"],
            &["--play", "--world", "w"],
            &["--play", "default", "--world", "a", "--server", "a.b"],
            &["--play", "default", "--world", "a", "--world", "b"],
            &["--play", "default", "--world", "../x"],
            &["--play", "default", "--world", "-demo"],
            &["--play", "default", "--server", "bad host"],
            &["--play", "../x"],
            &["--play", ""],
            &["--play", &long],
            &["--play", "default", "--world", &long],
        ] {
            assert_eq!(parse(&args(bad)), None, "{bad:?}");
        }
        let os = ["C:\\x.exe", "--play", "default"].map(std::ffi::OsString::from);
        assert_eq!(from_os_args(os), intent(None));
    }

    #[test]
    fn an_intent_is_taken_once() {
        let slot = IntentSlot::default();
        assert_eq!(slot.take(), None);
        let intent = LaunchIntent { profile_id: "default".into(), quick: Some(quick(QuickKind::World, "w")) };
        slot.put(intent.clone());
        assert_eq!(slot.take(), Some(intent.clone()));
        assert_eq!(slot.take(), None);
        let json = serde_json::to_value(&intent).unwrap();
        assert_eq!(json, serde_json::json!({ "profileId": "default", "quick": { "kind": "world", "target": "w" } }));
    }

    #[cfg(windows)]
    #[test]
    fn quoted_arguments_come_back_unchanged() {
        use windows::Win32::Foundation::{LocalFree, HLOCAL};
        use windows::Win32::UI::Shell::CommandLineToArgvW;
        let list = [
            "--world", "My World", "", "a\"b", "\"", "tail\\", "tail \\", "a\\\\\"b", "C:\\dir\\", "таб\tи пробел",
            "%PATH% & | ^",
        ];
        let line = crate::shell::wide(format!("x.exe {}", list.map(quote).join(" ")));
        let back: Vec<String> = unsafe {
            let mut n = 0;
            let argv = CommandLineToArgvW(windows::core::PCWSTR(line.as_ptr()), &mut n);
            assert!(!argv.is_null());
            let out = (1..n as usize).map(|i| (*argv.add(i)).to_string().unwrap()).collect();
            LocalFree(Some(HLOCAL(argv.cast())));
            out
        };
        assert_eq!(back, list);
    }

    #[test]
    fn names_fit_windows() {
        assert_eq!(clean_name("  Мой мир: 1/2?  "), "Мой мир 12");
        assert_eq!(clean_name("a<b>c\"d\\e|f*g\n"), "abcdefg");
        assert_eq!(clean_name("end. . "), "end");
        assert_eq!(clean_name(" .. "), "");
        assert_eq!(clean_name("con"), "_con");
        assert_eq!(clean_name("Nul.txt"), "_Nul.txt");
        assert_eq!(clean_name("COM7"), "_COM7");
        assert_eq!(clean_name("lpt¹ "), "_lpt¹");
        assert_eq!(clean_name("COM10"), "COM10");
        assert_eq!(clean_name("Console"), "Console");
        assert_eq!(clean_name(&"я".repeat(500)).chars().count(), MAX_NAME);
        assert_eq!(clean_name(&format!("{} b", "a".repeat(MAX_NAME - 1))), "a".repeat(MAX_NAME - 1));
        assert_eq!(shortcut_name("??", "Профиль"), "Профиль");
        assert_eq!(shortcut_name("", "..."), "Phase Core");
    }

    #[test]
    fn a_taken_name_gets_a_number() {
        let d = TempDir::new("lnk-names");
        std::fs::write(d.path().join("Игра.lnk"), b"foreign").unwrap();
        std::fs::create_dir(d.path().join("Игра (2).lnk")).unwrap();
        assert_eq!(reserve(d.path(), "Игра").unwrap(), d.path().join("Игра (3).lnk"));
        assert_eq!(reserve(d.path(), "Игра").unwrap(), d.path().join("Игра (4).lnk"));
        assert_eq!(std::fs::read(d.path().join("Игра.lnk")).unwrap(), b"foreign");
        assert!(reserve(&d.path().join("нет"), "Игра").is_err());
    }

    fn profile(paths: &Paths, mc: &str) -> Profile {
        let mut p = ProfilesState::fresh(paths, 0, Language::Ru).active().clone();
        p.mc_version = mc.into();
        p
    }

    #[test]
    fn a_wrong_target_leaves_nothing_behind() {
        let d = TempDir::new("lnk-target");
        let paths = Paths::new(d.path().join("data"));
        let desk = d.path().join("desk");
        std::fs::create_dir_all(&desk).unwrap();
        let exe = d.path().join("app.exe");
        let make = |mc: &str, q: QuickPlay| create(&desk, &exe, &profile(&paths, mc), &paths, Some(&q), "x");
        let code = |r: ApiResult<ShortcutResult>| r.unwrap_err().code;
        assert_eq!(code(make("1.21.1", quick(QuickKind::World, "Нет"))), ErrorCode::NotFound);
        assert_eq!(code(make("1.21.1", quick(QuickKind::Server, "bad host"))), ErrorCode::InvalidInput);
        assert_eq!(code(make("1.19.4", quick(QuickKind::Server, "a.b"))), ErrorCode::InvalidInput);
        assert_eq!(std::fs::read_dir(&desk).unwrap().count(), 0);
    }

    #[cfg(windows)]
    #[test]
    fn a_real_shortcut_reads_back() {
        use windows::core::{Interface, PCWSTR};
        use windows::Win32::System::Com::{CoCreateInstance, IPersistFile, CLSCTX_INPROC_SERVER, STGM_READ};
        use windows::Win32::UI::Shell::{IShellLinkW, ShellLink, SLGP_RAWPATH};

        let d = TempDir::new("lnk ярлык");
        let paths = Paths::new(d.path().join("data"));
        let p = profile(&paths, "1.21.1");
        std::fs::create_dir_all(paths.game_dir(&p.id).unwrap().join("saves").join("Мой мир")).unwrap();
        let exe = d.path().join("Phase Core.exe");
        std::fs::write(&exe, b"").unwrap();
        let world = quick(QuickKind::World, "Мой мир");
        let made = create(d.path(), &exe, &p, &paths, Some(&world), "Мир?").unwrap();
        assert_eq!(made.file_name, "Мир.lnk");
        assert_eq!(create(d.path(), &exe, &p, &paths, None, "Мир").unwrap().file_name, "Мир (2).lnk");

        let file = crate::shell::wide(d.path().join(&made.file_name));
        let [target, arguments, folder, icon] = crate::shell::with_com(|| unsafe {
            let shell: IShellLinkW = CoCreateInstance(&ShellLink, None, CLSCTX_INPROC_SERVER)?;
            shell.cast::<IPersistFile>()?.Load(PCWSTR(file.as_ptr()), STGM_READ)?;
            let text = |b: &[u16]| String::from_utf16_lossy(&b[..b.iter().position(|c| *c == 0).unwrap_or(b.len())]);
            let mut buf = [[0u16; 1024]; 4];
            let mut index = -1;
            shell.GetPath(&mut buf[0], std::ptr::null_mut(), SLGP_RAWPATH.0 as u32)?;
            shell.GetArguments(&mut buf[1])?;
            shell.GetWorkingDirectory(&mut buf[2])?;
            shell.GetIconLocation(&mut buf[3], &mut index)?;
            assert_eq!(index, 0);
            Ok(buf.map(|b| text(&b)))
        })
        .unwrap();
        // Система может вернуть путь с длинными именами вместо коротких из %TEMP%.
        let same = |a: &str, b: &Path| std::fs::canonicalize(a).unwrap() == std::fs::canonicalize(b).unwrap();
        assert!(same(&target, &exe), "{target}");
        assert!(same(&icon, &exe), "{icon}");
        assert!(same(&folder, d.path()), "{folder}");
        assert_eq!(arguments, "--play default --world \"Мой мир\"");
    }
}
