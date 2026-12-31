//! Проверка модов до запуска: каких библиотек нет, какие выключены или не той версии, что не уживается вместе.
//! Правила те же, что у Fabric Loader; сомнения — в пользу запуска.

use crate::content::{self, ContentIndex, ContentKind};
use crate::core;
use crate::error::{ApiError, ApiResult, ErrorCode};
use crate::fabric_meta::{self, FabricMeta};
use crate::net;
use crate::paths::is_safe_file_name;
use serde::Serialize;
use std::collections::BTreeMap;
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use std::time::SystemTime;

const MAX_JAR: u64 = 64 << 20;
/// Сколько версий проекта скачать в поисках подходящей.
const MAX_TRIES: usize = 5;
/// Приходят с самим Fabric Loader: в `mods/` их нет и не должно быть.
/// Файл, которым игрок или сборка сами правят зависимости модов: наша проверка их не знает.
const OVERRIDES: &str = "config/fabric_loader_dependencies.json";
const WITH_LOADER: &[&str] = &["mixinextras", "fabric-loader"];

#[derive(Serialize, Debug, Clone, Copy, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum ProblemKind {
    /// Нужного мода нет.
    Missing,
    /// Нужный мод есть, но выключен.
    Disabled,
    /// Нужный мод стоит не той версии.
    Version,
    /// Мод объявил другой несовместимым.
    Conflict,
    /// Мод для другой версии Minecraft.
    Game,
    /// Нужен другой Fabric Loader.
    Loader,
    /// Нужна другая Java.
    Java,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ModProblem {
    pub kind: ProblemKind,
    /// Файл, id и название мода, который не запустится.
    pub file: String,
    pub id: String,
    pub name: String,
    /// Id и название того, что ему нужно или мешает.
    pub need: String,
    pub need_name: String,
    /// Подходящие версии; пусто — любая.
    pub wants: Vec<String>,
    /// Версия, которая стоит сейчас.
    pub found: Option<String>,
    /// Файл того, что мешает или не той версии; `None` — вложено в другой мод или не мод.
    pub need_file: Option<String>,
    /// Выключенный файл, который достаточно включить.
    pub fix_file: Option<String>,
}

/// С чем запускается игра. `None` — пока неизвестно, не проверяем.
#[derive(Debug, Clone, Default)]
pub struct Env {
    pub mc: String,
    pub loader: Option<String>,
    pub java: Option<u32>,
}

/// С чем профиль запускали в последний раз: до запуска Java и загрузчик ещё не выбраны.
static LAST: Mutex<BTreeMap<String, Env>> = Mutex::new(BTreeMap::new());

pub fn remember(profile_id: &str, env: &Env) {
    LAST.lock().unwrap_or_else(|e| e.into_inner()).insert(profile_id.to_string(), env.clone());
}

/// Окружение прошлого запуска, если версия игры с тех пор не менялась.
pub fn remembered(profile_id: &str, mc: &str) -> Option<Env> {
    LAST.lock().unwrap_or_else(|e| e.into_inner()).get(profile_id).filter(|e| e.mc == mc).cloned()
}

struct Installed {
    file: String,
    meta: FabricMeta,
    nested: Vec<FabricMeta>,
}

/// `Err(true)` — мод для Fabric, описание которого мы не разобрали; `Err(false)` — не мод для Fabric.
type Parsed = Result<(FabricMeta, Vec<FabricMeta>), bool>;

/// Разобранные файлы: список модов перечитывается часто, а меняется редко.
static SEEN: Mutex<BTreeMap<PathBuf, (u64, Option<SystemTime>, Parsed)>> = Mutex::new(BTreeMap::new());

fn parse(path: &Path) -> Parsed {
    let info = std::fs::metadata(path).map_err(|_| true)?;
    let (len, time) = (info.len(), info.modified().ok());
    if let Some((l, t, parsed)) = SEEN.lock().unwrap_or_else(|e| e.into_inner()).get(path) {
        if (*l, *t) == (len, time) && time.is_some() {
            return parsed.clone();
        }
    }
    let parsed = fabric_meta::read_jar_with_nested(path).ok_or_else(|| fabric_meta::is_fabric_jar(path));
    SEEN.lock().unwrap_or_else(|e| e.into_inner()).insert(path.to_path_buf(), (len, time, parsed.clone()));
    parsed
}

#[derive(Default)]
struct Mods {
    /// Включённые, с повторами: из одинаковых Fabric выбирает сам.
    on: Vec<Installed>,
    off: Vec<Installed>,
    /// Только для сервера: на клиенте не загружаются.
    server: Vec<FabricMeta>,
    /// Среди включённых есть мод, описание которого мы не разобрали.
    unknown: bool,
}

fn read(game_dir: &Path) -> Mods {
    let dir = ContentKind::Mod.dir(game_dir);
    let mut out = Mods::default();
    let mut files: Vec<String> = std::fs::read_dir(&dir)
        .map(|d| d.flatten().map(|e| e.file_name().to_string_lossy().to_string()).collect())
        .unwrap_or_default();
    files.sort();
    for file in files {
        let base = content::base_name(&file);
        // Скрытые файлы Fabric не загружает; среди них и наши недокачанные.
        if file.starts_with('.') || !base.ends_with(".jar") {
            continue;
        }
        let (meta, mut nested) = match parse(&dir.join(&file)) {
            Ok(m) => m,
            Err(fabric) => {
                out.unknown |= fabric && base == file;
                continue;
            }
        };
        let enabled = base == file;
        if enabled {
            let server = |m: &&FabricMeta| m.environment == "server";
            out.server.extend(std::iter::once(&meta).chain(&nested).filter(server).cloned());
        }
        if meta.environment == "server" {
            continue;
        }
        nested.retain(|m| m.environment != "server");
        let list = if enabled { &mut out.on } else { &mut out.off };
        list.push(Installed { file, meta, nested });
    }
    out
}

fn builtin(id: &str, name: &str, version: &str) -> FabricMeta {
    FabricMeta { id: id.into(), name: name.into(), version: version.into(), ..Default::default() }
}

/// Все причины, по которым Fabric Loader остановит запуск. В сомнительных случаях молчим: лишний отказ хуже,
/// чем ошибка, о которой Fabric скажет сам.
pub fn check(game_dir: &Path, env: &Env) -> Vec<ModProblem> {
    if game_dir.join(OVERRIDES).exists() {
        return Vec::new();
    }
    let mods = read(game_dir);
    let mut system = Vec::new();
    let mut skip: Vec<&str> = WITH_LOADER.to_vec();
    // У снимков и предрелизов Fabric своя запись версии: их не судим.
    if fabric_meta::is_semver(&env.mc) && !env.mc.contains('-') {
        system.push(builtin("minecraft", "Minecraft", &env.mc));
    } else {
        skip.push("minecraft");
    }
    match &env.loader {
        Some(v) => system.push(builtin("fabricloader", "Fabric Loader", v)),
        None => skip.push("fabricloader"),
    }
    match env.java {
        Some(v) => system.push(builtin("java", "Java", &v.to_string())),
        None => skip.push("java"),
    }
    let look = Look { mods: &mods, system: &system, skip: &skip };
    let faults: Vec<Vec<ModProblem>> = mods.on.iter().map(|m| look.faults(&m.file, &m.meta)).collect();
    let mut out = Vec::new();
    for (i, m) in mods.on.iter().enumerate() {
        // Одному id Fabric берёт одного: другую версию того же мода или мод, который его заменяет (`provides`).
        // Если замена здорова, этот просто не загрузится. Из одинаково больных называем самый новый.
        let replaced = mods.on.iter().enumerate().filter(|(k, o)| *k != i && o.meta.answers_to(&m.meta.id)).any(|(k, o)| {
            let newer = fabric_meta::compare(&o.meta.version, &m.meta.version);
            faults[k].is_empty() || (o.meta.id == m.meta.id && (newer.is_gt() || (newer.is_eq() && k < i)))
        });
        let inner = mods.on.iter().flat_map(|o| &o.nested).any(|n| n.answers_to(&m.meta.id) && look.faults("", n).is_empty());
        if !replaced && !inner {
            out.extend(faults[i].iter().cloned());
        }
    }
    out
}

/// Что видит мод вокруг себя.
struct Look<'a> {
    mods: &'a Mods,
    system: &'a [FabricMeta],
    skip: &'a [&'a str],
}

impl Look<'_> {
    fn file_of(&self, p: &FabricMeta) -> Option<String> {
        self.mods.on.iter().find(|m| std::ptr::eq(&m.meta, p)).map(|m| m.file.clone())
    }

    fn faults(&self, file: &str, meta: &FabricMeta) -> Vec<ModProblem> {
        let problem = |kind, need: &str| ModProblem {
            kind,
            file: file.to_string(),
            id: meta.id.clone(),
            name: meta.label().to_string(),
            need: need.to_string(),
            need_name: need.to_string(),
            wants: Vec::new(),
            found: None,
            need_file: None,
            fix_file: None,
        };
        let mods = self.mods;
        let mut out = Vec::new();
        for (id, wants) in meta.depends.iter().filter(|(id, _)| !self.skip.contains(&id.as_str())) {
            let fits = |p: &FabricMeta| p.answers_to(id) && fabric_meta::matches_any(&p.version, wants);
            let own = |m: &'_ Installed| std::iter::once(&m.meta).chain(&m.nested).any(fits);
            let have: Vec<&FabricMeta> = mods
                .on
                .iter()
                .flat_map(|m| std::iter::once(&m.meta).chain(&m.nested))
                .chain(self.system)
                .filter(|p| p.answers_to(id))
                .collect();
            // Зависимость от серверного мода Fabric на клиенте прощает.
            if have.iter().any(|p| fits(p)) || (have.is_empty() && mods.server.iter().any(|p| p.id == *id && fits(p))) {
                continue;
            }
            let spare = mods.off.iter().find(|m| own(m));
            let kind = match id.as_str() {
                "minecraft" => ProblemKind::Game,
                "fabricloader" => ProblemKind::Loader,
                "java" => ProblemKind::Java,
                _ if !have.is_empty() => ProblemKind::Version,
                _ if spare.is_some() => ProblemKind::Disabled,
                _ => ProblemKind::Missing,
            };
            // Нужное может лежать в моде, который мы не прочитали.
            if mods.unknown && matches!(kind, ProblemKind::Missing | ProblemKind::Disabled | ProblemKind::Version) {
                continue;
            }
            // Говорим про отдельный мод, если он есть: вложенную копию игрок не видит. Из нескольких — про новый.
            let shown = have.iter().copied().max_by(|a, b| {
                self.file_of(a).is_some().cmp(&self.file_of(b).is_some()).then_with(|| fabric_meta::compare(&a.version, &b.version))
            });
            let known = shown.map(|p| p.label()).or(spare.map(|o| o.meta.label()));
            out.push(ModProblem {
                need_name: known.unwrap_or(id).to_string(),
                wants: if wants.iter().any(|w| w == "*") { Vec::new() } else { wants.clone() },
                found: shown.map(|p| p.version.clone()),
                need_file: shown.and_then(|p| self.file_of(p)),
                fix_file: spare.filter(|_| kind == ProblemKind::Disabled).map(|o| o.file.clone()),
                ..problem(kind, id)
            });
        }
        for (id, alts) in meta.breaks.iter().filter(|(id, _)| !self.skip.contains(&id.as_str())) {
            let clash = |p: &FabricMeta| p.answers_to(id) && fabric_meta::matches_any(&p.version, alts);
            // Вложенную библиотеку Fabric просто не загрузит, а из нескольких одинаковых модов возьмёт подходящий.
            let hit = mods.on.iter().map(|m| &m.meta).chain(self.system).find(|p| {
                let mut same = mods.on.iter().flat_map(|m| std::iter::once(&m.meta).chain(&m.nested)).filter(|q| q.answers_to(&p.id));
                p.id != meta.id && clash(p) && same.all(clash)
            });
            if let Some(p) = hit {
                out.push(ModProblem {
                    need_name: p.label().to_string(),
                    found: Some(p.version.clone()),
                    need_file: self.file_of(p),
                    ..problem(ProblemKind::Conflict, id)
                });
            }
        }
        out
    }
}

fn plain(s: &str) -> String {
    s.chars().filter(|c| c.is_ascii_alphanumeric()).collect::<String>().to_ascii_lowercase()
}

/// То же для страницы профиля, до запуска: без того, что лаунчер сам поставит или поправит при старте.
pub fn check_idle(game_dir: &Path, env: &Env, with_core: bool) -> Vec<ModProblem> {
    let index = ContentIndex::load(game_dir);
    let ours = |id: &str| {
        id == "fabric" || id.starts_with("fabric-") || (with_core && core::CORE_MODS.iter().any(|(slug, _)| plain(slug) == plain(id)))
    };
    check(game_dir, env)
        .into_iter()
        .filter(|p| {
            let managed = index.items.get(&content::index_key(ContentKind::Mod, &p.file)).is_some_and(|r| r.core);
            let coming = matches!(p.kind, ProblemKind::Missing | ProblemKind::Disabled) && ours(&p.need);
            !managed && !coming
        })
        .collect()
}

/// Ошибка запуска: какие моды не дают игре открыться.
pub fn refuse(problems: &[ModProblem]) -> ApiError {
    let mut names: Vec<&str> = Vec::new();
    for p in problems {
        if !names.contains(&p.name.as_str()) {
            names.push(&p.name);
        }
    }
    ApiError::new(ErrorCode::ModsBroken, format!("Fabric не запустит моды: {}", names.join(", ")))
}

/// Проект и версия Modrinth, которые отвечают на id мода: id часто совпадает со слагом, но верим только
/// содержимому файла. Если самая свежая не подходит под `wants`, смотрим несколько прежних.
pub async fn find_project(client: &reqwest::Client, need: &str, wants: &[String], mc: &str) -> ApiResult<(String, String)> {
    let mut slugs = vec![need.to_string()];
    let dashed = need.replace('_', "-");
    if dashed != need {
        slugs.push(dashed);
    }
    for slug in slugs.iter().filter(|s| content::is_modrinth_id(s)) {
        let url = content::versions_url(slug, ContentKind::Mod, mc)?;
        let resp = net::get_raw(client, &url).await?;
        if resp.status().as_u16() == 404 {
            continue;
        }
        let resp = resp.error_for_status().map_err(|_| ApiError::network("Modrinth ответил ошибкой. Попробуй ещё раз"))?;
        let versions: Vec<content::MrVersion> =
            serde_json::from_str(&net::read_text(resp, &url).await?).map_err(|_| ApiError::network("Некорректный ответ от Modrinth"))?;
        for (v, f) in content::suitable_versions(&versions, ContentKind::Mod, mc).into_iter().take(MAX_TRIES) {
            let data = net::get_bytes_max(client, &f.url, MAX_JAR).await?;
            if !net::bytes_match(&data, &f.hash()?) {
                return Err(ApiError::network("Файл повреждён при загрузке"));
            }
            // Проект с похожим слагом, но другим модом внутри: дальше смотреть нечего.
            let Some(meta) = fabric_meta::read_jar_bytes(&data).filter(|m| m.answers_to(need)) else { break };
            let fits = wants.is_empty() || fabric_meta::matches_any(&meta.version, wants);
            if fits && content::is_modrinth_id(&v.project_id) {
                return Ok((v.project_id.clone(), v.id.clone()));
            }
        }
    }
    Err(ApiError::not_found(format!("На Modrinth нет точного совпадения для {need}")))
}

/// Мод уже скачан файлом `base`: включает его и выключает файл, который он заменил, если тот не из каталога
/// и остался рядом.
pub fn settle(game_dir: &Path, base: &str, replaced: Option<&str>) -> ApiResult<()> {
    let dir = ContentKind::Mod.dir(game_dir);
    let Some((path, enabled)) = content::existing_path(&dir, base) else {
        return Err(ApiError::not_found("Файл удалили, пока шла установка"));
    };
    if let Some(old) = replaced.filter(|o| content::base_name(o) != base && is_safe_file_name(o) && dir.join(o).is_file()) {
        content::set_enabled(game_dir, ContentKind::Mod, old, false)?;
    }
    if !enabled {
        let file = path.file_name().unwrap_or_default().to_string_lossy().to_string();
        content::set_enabled(game_dir, ContentKind::Mod, &file, true)?;
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::util::TempDir;

    fn env() -> Env {
        Env { mc: "1.21.1".into(), loader: Some("0.16.14".into()), java: Some(21) }
    }

    fn game(files: &[(&str, &str)]) -> (TempDir, PathBuf) {
        let tmp = TempDir::new("modcheck");
        let dir = tmp.path().to_path_buf();
        std::fs::create_dir_all(dir.join("mods")).unwrap();
        for (name, json) in files {
            std::fs::write(dir.join("mods").join(name), fabric_meta::test_jar(json)).unwrap();
        }
        (tmp, dir)
    }

    fn kinds(list: &[ModProblem]) -> Vec<(ProblemKind, &str, &str)> {
        list.iter().map(|p| (p.kind, p.name.as_str(), p.need.as_str())).collect()
    }

    #[test]
    fn healthy_mods_have_no_problems() {
        let (_t, d) = game(&[
            ("a.jar", r#"{"id":"a","version":"1.0","depends":{"minecraft":"~1.21","fabricloader":">=0.15","java":">=21","lib":">=2","mixinextras":"*"}}"#),
            ("lib.jar", r#"{"id":"lib-new","version":"2.1","provides":["lib"]}"#),
            ("server.jar", r#"{"id":"srv","version":"1","environment":"server","depends":{"nothing":"*"}}"#),
            ("off.jar.disabled", r#"{"id":"off","version":"1","depends":{"nothing":"*"}}"#),
            ("not-fabric.jar", "{}"),
        ]);
        assert_eq!(check(&d, &env()), vec![]);
        assert_eq!(check(&d.join("no-such-folder"), &env()), vec![]);
    }

    #[test]
    fn names_every_kind_of_problem() {
        let (_t, d) = game(&[
            ("a.jar", r#"{"id":"a","name":"A","version":"1","depends":{"gone":">=3"}}"#),
            ("b.jar", r#"{"id":"b","name":"B","version":"1","depends":{"asleep":"*"}}"#),
            ("c.jar", r#"{"id":"c","name":"C","version":"1","depends":{"old":">=2"}}"#),
            ("d.jar", r#"{"id":"d","name":"D","version":"1","breaks":{"old":"<2"}}"#),
            ("e.jar", r#"{"id":"e","name":"E","version":"1","depends":{"minecraft":"1.20.1"}}"#),
            ("f.jar", r#"{"id":"f","name":"F","version":"1","depends":{"fabricloader":">=0.17"}}"#),
            ("g.jar", r#"{"id":"g","name":"G","version":"1","depends":{"java":">=25"}}"#),
            ("old.jar", r#"{"id":"old","name":"Old","version":"1.5"}"#),
            ("sleep.jar.disabled", r#"{"id":"asleep","name":"Sleep","version":"1"}"#),
        ]);
        let list = check(&d, &env());
        use ProblemKind::*;
        assert_eq!(
            kinds(&list),
            vec![
                (Missing, "A", "gone"),
                (Disabled, "B", "asleep"),
                (Version, "C", "old"),
                (Conflict, "D", "old"),
                (Game, "E", "minecraft"),
                (Loader, "F", "fabricloader"),
                (Java, "G", "java"),
            ]
        );
        assert_eq!(list[0].wants, vec![">=3"]);
        assert_eq!(list[1].fix_file.as_deref(), Some("sleep.jar.disabled"));
        assert_eq!((list[1].need_name.as_str(), list[1].wants.len()), ("Sleep", 0));
        assert_eq!(list[2].found.as_deref(), Some("1.5"));
        assert_eq!((list[2].need_file.as_deref(), list[3].need_file.as_deref()), (Some("old.jar"), Some("old.jar")));
        assert_eq!((list[4].id.as_str(), list[4].need_file.as_deref()), ("e", None));
        assert_eq!(refuse(&list[..2]).code, ErrorCode::ModsBroken);
    }

    #[test]
    fn a_need_met_by_a_server_mod_is_forgiven() {
        let lib = r#"{"id":"lib","version":"1","environment":"server"}"#;
        let (_t, d) = game(&[("a.jar", r#"{"id":"a","version":"1","depends":{"lib":"*"}}"#), ("lib.jar", lib)]);
        assert_eq!(check(&d, &env()), vec![]);
        // Выключенный или не той версии не считается, конфликтовать с ним не с чем.
        let (_t, d) = game(&[("a.jar", r#"{"id":"a","version":"1","depends":{"lib":"*"}}"#), ("lib.jar.disabled", lib)]);
        assert_eq!(kinds(&check(&d, &env())), vec![(ProblemKind::Missing, "a", "lib")]);
        let (_t, d) = game(&[("a.jar", r#"{"id":"a","version":"1","depends":{"lib":">=2"}}"#), ("lib.jar", lib)]);
        assert_eq!(kinds(&check(&d, &env())), vec![(ProblemKind::Missing, "a", "lib")]);
        let (_t, d) = game(&[("a.jar", r#"{"id":"a","version":"1","breaks":{"lib":"*"}}"#), ("lib.jar", lib)]);
        assert_eq!(check(&d, &env()), vec![]);
    }

    /// Так живут Sodium 0.6+ и Indium: Fabric молча не загружает Indium и запускает игру.
    #[test]
    fn a_mod_replaced_by_another_one_is_not_judged() {
        let needy = r#"{"id":"addon","version":"1.0","depends":{"engine":"0.5.11"}}"#;
        let (_t, d) = game(&[("addon.jar", needy), ("engine.jar", r#"{"id":"engine","version":"0.8.15","provides":["addon"]}"#)]);
        assert_eq!(check(&d, &env()), vec![]);
        let (_t, d) = game(&[("addon.jar", needy), ("engine.jar", r#"{"id":"engine","version":"0.8.15"}"#)]);
        assert_eq!(kinds(&check(&d, &env())), vec![(ProblemKind::Version, "addon", "engine")]);
    }

    #[test]
    fn a_disabled_file_of_the_wrong_version_is_no_help() {
        let (_t, d) = game(&[
            ("a.jar", r#"{"id":"a","version":"1","depends":{"lib":">=2"}}"#),
            ("lib.jar.disabled", r#"{"id":"lib","version":"1"}"#),
        ]);
        let list = check(&d, &env());
        assert_eq!(list[0].kind, ProblemKind::Missing);
        assert_eq!(list[0].fix_file, None);
    }

    #[test]
    fn a_found_version_takes_over_from_the_old_file() {
        let (_t, d) = game(&[
            ("lib-old.jar", r#"{"id":"lib","version":"1"}"#),
            ("lib-new.jar.disabled", r#"{"id":"lib","version":"2"}"#),
        ]);
        settle(&d, "lib-new.jar", Some("lib-old.jar")).unwrap();
        assert!(d.join("mods/lib-new.jar").is_file() && d.join("mods/lib-old.jar.disabled").is_file());
        settle(&d, "lib-new.jar", Some("../lib-new.jar")).unwrap();
        settle(&d, "lib-new.jar", Some("lib-new.jar")).unwrap();
        assert!(settle(&d, "gone.jar", None).is_err());
        assert!(d.join("mods/lib-new.jar").is_file());
    }

    #[test]
    fn the_last_launch_is_forgotten_when_the_game_version_changes() {
        remember("p-last", &env());
        assert_eq!(remembered("p-last", "1.21.1").and_then(|e| e.java), Some(21));
        assert!(remembered("p-last", "1.21.4").is_none());
    }

    #[test]
    fn doubts_are_settled_in_favour_of_the_launch() {
        let needy = r#"{"id":"a","version":"1","depends":{"gone":"*"},"breaks":{"b":"*"}}"#;
        // Мод с описанием, которое мы не поняли, может нести нужную библиотеку; конфликт от этого не исчезает.
        let (_t, d) = game(&[("a.jar", needy), ("b.jar", r#"{"id":"b","version":"1"}"#), ("odd.jar", "{broken")]);
        assert_eq!(kinds(&check(&d, &env())), vec![(ProblemKind::Conflict, "a", "b")]);
        // Игрок сам поправил зависимости средствами Fabric.
        std::fs::create_dir_all(d.join("config")).unwrap();
        std::fs::write(d.join("config/fabric_loader_dependencies.json"), "{}").unwrap();
        assert_eq!(check(&d, &env()), vec![]);
    }

    #[test]
    fn a_strange_file_name_still_counts_and_a_hidden_one_does_not() {
        let (_t, d) = game(&[
            ("a.jar", r#"{"id":"a","version":"1","depends":{"lib":"*"}}"#),
            ("lib..v2.jar", r#"{"id":"lib","version":"2"}"#),
            (".phase-new-c.jar", r#"{"id":"c","version":"1","depends":{"gone":"*"}}"#),
        ]);
        assert_eq!(check(&d, &env()), vec![]);
    }

    #[test]
    fn an_old_copy_inside_another_mod_is_not_a_conflict() {
        let (_t, d) = game(&[
            ("a.jar", r#"{"id":"a","version":"1","breaks":{"lib":"<2"}}"#),
            ("lib.jar", r#"{"id":"lib","version":"2"}"#),
            ("host.jar", r#"{"id":"host","version":"1"}"#),
        ]);
        let nested = |v: &str| fabric_meta::test_jar_with(r#"{"id":"host","version":"1"}"#, &[("lib", &format!(r#"{{"id":"lib","version":"{v}"}}"#))]);
        std::fs::write(d.join("mods/host.jar"), nested("1.0")).unwrap();
        assert_eq!(check(&d, &env()), vec![]);
        // Одна вложенная: Fabric её просто не загрузит.
        std::fs::remove_file(d.join("mods/lib.jar")).unwrap();
        assert_eq!(check(&d, &env()), vec![]);
        std::fs::write(d.join("mods/lib.jar"), fabric_meta::test_jar(r#"{"id":"lib","version":"1.5"}"#)).unwrap();
        assert_eq!(kinds(&check(&d, &env())), vec![(ProblemKind::Conflict, "a", "lib")]);
        // Показываем отдельный мод, а не вложенную копию.
        std::fs::write(d.join("mods/a.jar"), fabric_meta::test_jar(r#"{"id":"a","version":"1","depends":{"lib":">=3"}}"#)).unwrap();
        let list = check(&d, &env());
        assert_eq!((list[0].found.as_deref(), list[0].need_file.as_deref()), (Some("1.5"), Some("lib.jar")));
    }

    #[test]
    fn of_two_files_of_one_mod_fabric_takes_the_one_that_works() {
        let (bad, good) = (r#"{"id":"a","version":"1","depends":{"gone":"*"}}"#, r#"{"id":"a","version":"2"}"#);
        let (_t, d) = game(&[("a-1.jar", bad), ("a-2.jar", good)]);
        assert_eq!(check(&d, &env()), vec![]);
        let (_t, d) = game(&[("a-3.jar", r#"{"id":"a","version":"3","depends":{"gone":"*"}}"#), ("a-2.jar", good)]);
        assert_eq!(check(&d, &env()), vec![]);
        // Оба не запустятся: называем один, новый.
        let (_t, d) = game(&[("a-1.jar", bad), ("a-3.jar", r#"{"id":"a","version":"3","depends":{"lost":"*"}}"#)]);
        assert_eq!(kinds(&check(&d, &env())), vec![(ProblemKind::Missing, "a", "lost")]);
    }

    #[test]
    fn an_older_copy_can_meet_a_need() {
        let (_t, d) = game(&[
            ("a.jar", r#"{"id":"a","version":"1","depends":{"lib":"<2"}}"#),
            ("lib-1.jar", r#"{"id":"lib","version":"1"}"#),
            ("lib-2.jar", r#"{"id":"lib","version":"2"}"#),
        ]);
        assert_eq!(check(&d, &env()), vec![]);
    }

    #[test]
    fn unknown_surroundings_are_not_judged() {
        let (_t, d) = game(&[("a.jar", r#"{"id":"a","version":"1","depends":{"minecraft":"1.20","fabricloader":">=9","java":">=99"},"breaks":{"minecraft":"*"}}"#)]);
        assert_eq!(check(&d, &Env { mc: "26w01a".into(), ..Default::default() }), vec![]);
    }

    #[test]
    fn before_a_launch_our_own_files_are_not_missing() {
        let (_t, d) = game(&[
            ("a.jar", r#"{"id":"a","version":"1","depends":{"fabric-api":"*","fabric-rendering-v1":"*","ferritecore":"*","gone":"*"}}"#),
        ]);
        let all = check(&d, &env());
        assert_eq!(all.len(), 4);
        assert_eq!(kinds(&check_idle(&d, &env(), true)), vec![(ProblemKind::Missing, "a", "gone")]);
        assert_eq!(check_idle(&d, &env(), false).len(), 2, "without the core nobody installs FerriteCore");
    }
}
