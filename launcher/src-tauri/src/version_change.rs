//! Смена версии Minecraft у профиля: что станет с модами игрока и сама замена файлов.
//! Файлы лаунчера от прежней версии убираются: под новую их ставит запуск (`core::sync`).

use crate::content::{self, ContentIndex, ContentKind, ContentRecord, MrFile, MrVersion, DISABLED_SUFFIX};
use crate::error::{ApiError, ApiResult, ErrorCode};
use crate::fabric_meta::{self, FabricMeta, Links};
use crate::net;
use crate::paths::{is_safe_file_name, safe_subdir};
use crate::profiles::ProfilesState;
use crate::updates;
use crate::util::now_ms;
use anyhow::{bail, Context, Result};
use futures::stream::{self, StreamExt, TryStreamExt};
use serde::{Deserialize, Serialize};
use std::collections::{BTreeSet, HashMap};
use std::path::{Path, PathBuf};

pub const VERSION_EVENT: &str = "version://progress";
const ROOT_PREFIX: &str = "version-change-";
const MAX_JAR_BYTES: u64 = 200 << 20;

#[derive(Serialize, Debug, Clone, Copy, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum Outcome {
    Keep,
    Update,
    Disable,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct VersionChangeItem {
    pub file: String,
    pub name: String,
    pub icon_url: Option<String>,
    pub result: Outcome,
    pub new_version: Option<String>,
}

#[derive(Serialize, Debug, Clone)]
pub struct VersionChange {
    pub mods: Vec<VersionChangeItem>,
    /// Названия закреплённых модов: смена версии снимет закрепление.
    pub unpinned: Vec<String>,
}

#[derive(Serialize, Debug, Clone)]
#[serde(rename_all = "camelCase")]
pub struct VersionChangeResult {
    pub profiles: ProfilesState,
    pub updated: usize,
    /// Названия выключенных модов.
    pub disabled: Vec<String>,
    /// Названия модов, с которых снято закрепление.
    pub unpinned: Vec<String>,
}

#[derive(Serialize, Debug, Clone)]
#[serde(rename_all = "camelCase")]
pub struct VersionProgress {
    pub profile_id: String,
    pub current: u64,
    pub total: u64,
}

/// Решение по одному моду; `new` — что поставить вместо него.
#[derive(Debug, Clone)]
pub struct Step {
    pub item: VersionChangeItem,
    new: Option<(MrVersion, MrFile)>,
    /// Fabric API игрока: свежий поставит сам лаунчер, старый файл ему не помеха.
    supplied: bool,
}

struct Local {
    file: String,
    sha1: String,
    record: Option<ContentRecord>,
    meta: Option<FabricMeta>,
    links: Option<Links>,
}

/// Включённые моды не из ядра.
fn local_mods(game_dir: &Path) -> Vec<Local> {
    let index = ContentIndex::load(game_dir);
    updates::mod_files(game_dir)
        .into_iter()
        .filter(|(file, _)| !file.ends_with(DISABLED_SUFFIX))
        .filter_map(|(file, path)| {
            let record = index.record(ContentKind::Mod, &file).cloned();
            if record.as_ref().is_some_and(|r| r.core) {
                return None;
            }
            let jar = fabric_meta::read_jar_with_nested(&path);
            Some(Local {
                sha1: updates::sha1_of(&path)?,
                links: jar.as_ref().map(|(meta, nested)| Links::new(meta, nested)),
                meta: jar.map(|(meta, _)| meta),
                file,
                record,
            })
        })
        .collect()
}

/// `fabric.mod.json` прямо называет версии игры, и `mc` среди них.
fn declares(meta: Option<&FabricMeta>, mc: &str) -> bool {
    meta.and_then(|m| m.depends.get("minecraft"))
        .is_some_and(|alts| alts.iter().any(|p| p.trim() != "*" && fabric_meta::matches(mc, p)))
}

/// `current` — версия Modrinth по sha1 файла, `candidates` — версии проекта под `mc`.
fn plan(
    local: &[Local],
    current: &HashMap<String, MrVersion>,
    candidates: &HashMap<String, Vec<MrVersion>>,
    projects: &HashMap<String, (String, Option<String>)>,
    mc: &str,
) -> Vec<Step> {
    local
        .iter()
        .map(|l| {
            let known = current.get(&l.sha1);
            let (result, new) = match known {
                None if declares(l.meta.as_ref(), mc) => (Outcome::Keep, None),
                None => (Outcome::Disable, None),
                Some(cur) => {
                    let suitable: Vec<MrVersion> = candidates
                        .get(&cur.project_id)
                        .map(|all| all.iter().filter(|v| updates::fits_game(v, mc)).cloned().collect())
                        .unwrap_or_default();
                    match content::pick_version(&suitable, ContentKind::Mod, mc) {
                        Some((v, _)) if v.files.iter().any(|f| same_sha1(f, &l.sha1)) => (Outcome::Keep, None),
                        // Как в обновлениях: релиз не меняем на менее стабильную сборку.
                        Some((v, _)) if content::rank(&v.version_type) <= content::rank(&cur.version_type) => {
                            match updates::pick_jar(v) {
                                Some(f) => (Outcome::Update, Some((v.clone(), f.clone()))),
                                None => (Outcome::Disable, None),
                            }
                        }
                        _ => (Outcome::Disable, None),
                    }
                }
            };
            let project = known.and_then(|v| projects.get(&v.project_id));
            let rec = l.record.as_ref();
            let name = rec
                .and_then(|r| r.name.clone())
                .or_else(|| project.map(|p| p.0.clone()).filter(|n| !n.is_empty()))
                .or_else(|| l.meta.as_ref().map(|m| m.label().to_string()))
                .unwrap_or_else(|| l.file.trim_end_matches(".jar").to_string());
            Step {
                item: VersionChangeItem {
                    file: l.file.clone(),
                    name,
                    icon_url: rec.and_then(|r| r.icon_url.clone()).or_else(|| project.and_then(|p| p.1.clone())),
                    result,
                    new_version: new.as_ref().map(|(v, _)| v.version_number.clone()).filter(|v| !v.is_empty()),
                },
                new,
                supplied: l.meta.as_ref().is_some_and(|m| m.id == crate::core::FABRIC_API_SLUG),
            }
        })
        .collect()
}

/// Мод без своей библиотеки не запустится и остановит игру: выключаем и его. Обновлённому моду верим по
/// Modrinth — новой сборке старая библиотека могла стать не нужна. Fabric API ставит сам лаунчер.
fn disable_orphans(local: &[Local], current: &HashMap<String, MrVersion>, steps: &mut [Step]) {
    let project = |l: &Local| current.get(&l.sha1).map(|v| v.project_id.clone());
    let mut links: Vec<Links> = Vec::new();
    for (l, step) in local.iter().zip(steps.iter()) {
        // Номер вместо id: два файла одного мода решаются по отдельности.
        let mut own = l.links.clone().unwrap_or_default();
        own.id = links.len().to_string();
        if let Some((new, _)) = &step.new {
            let wanted: Vec<&String> =
                new.dependencies.iter().filter(|d| d.dependency_type == "required").filter_map(|d| d.project_id.as_ref()).collect();
            own.needs = local
                .iter()
                .filter(|o| project(o).is_some_and(|p| wanted.contains(&&p)))
                .filter_map(|o| o.meta.as_ref().map(|m| m.id.clone()))
                .collect();
        }
        links.push(own);
    }
    let off = (0..steps.len())
        .filter(|i| steps[*i].item.result == Outcome::Disable)
        .filter(|i| !steps[*i].supplied)
        .map(|i| i.to_string()).collect::<BTreeSet<_>>();
    let all: Vec<&Links> = links.iter().collect();
    for i in fabric_meta::with_dependents(&all, &off) {
        let step = &mut steps[i.parse::<usize>().unwrap_or_default()];
        step.item.result = Outcome::Disable;
        step.item.new_version = None;
        step.new = None;
    }
}

fn same_sha1(file: &MrFile, sha1: &str) -> bool {
    file.hashes.sha1.as_deref().is_some_and(|h| h.eq_ignore_ascii_case(sha1))
}

pub async fn check(client: &reqwest::Client, game_dir: &Path, mc: &str) -> Result<Vec<Step>> {
    let dir = game_dir.to_path_buf();
    let local = tokio::task::spawn_blocking(move || local_mods(&dir)).await?;
    if local.is_empty() {
        return Ok(Vec::new());
    }
    let hashes: Vec<String> = local.iter().map(|l| l.sha1.clone()).collect();
    let current = updates::known_versions(client, &hashes).await?;
    let mut ids: Vec<&str> = current.values().map(|v| v.project_id.as_str()).filter(|i| content::is_modrinth_id(i)).collect();
    ids.sort();
    ids.dedup();
    // Запросы владеют своими данными: иначе будущее команды Tauri не проходит проверку `Send`.
    let requests: Vec<_> = ids
        .iter()
        .map(|id| {
            let (client, id, mc) = (client.clone(), id.to_string(), mc.to_string());
            async move {
                let list = content::fetch_versions(&client, &id, ContentKind::Mod, &mc).await?;
                anyhow::Ok((id, list))
            }
        })
        .collect();
    let candidates: HashMap<String, Vec<MrVersion>> =
        stream::iter(requests).buffer_unordered(6).try_collect().await?;
    let projects = updates::projects(client, ids.into_iter()).await?;
    let mut steps = plan(&local, &current, &candidates, &projects, mc);
    disable_orphans(&local, &current, &mut steps);
    Ok(steps)
}

/// Названия закреплённых модов профиля.
pub fn pinned_names(game_dir: &Path) -> Vec<String> {
    content::list_items(game_dir, ContentKind::Mod).into_iter().filter(|i| i.pinned).map(|i| i.name).collect()
}

/// Закрепление держало версию под прежнюю игру — под новую его нет.
fn unpin_all(index: &mut ContentIndex) {
    index.items.retain(|_, r| !r.is_pin_only());
    index.items.values_mut().for_each(|r| r.pinned = false);
}

/// Всё скачано и проверено; `mods/` ещё не менялась.
pub struct Ready {
    steps: Vec<Step>,
    /// Своя папка этой смены в `.phase/`: новые файлы, отложенные старые и журнал.
    root: PathBuf,
    /// Версия, на которую переходит профиль.
    mc: String,
}

fn staging(root: &Path, n: usize) -> PathBuf {
    root.join("new").join(format!("{n}.jar"))
}

pub async fn prepare(
    client: &reqwest::Client,
    game_dir: &Path,
    mc: &str,
    progress: &dyn Fn(u64, u64),
) -> Result<Ready> {
    let steps = check(client, game_dir, mc).await?;
    let root = game_dir.join(".phase").join(format!("{ROOT_PREFIX}{}", now_ms()));
    let total = steps.iter().filter(|s| s.new.is_some()).count() as u64;
    progress(0, total);
    let mut done = 0;
    for (n, step) in steps.iter().enumerate() {
        let Some((_, file)) = &step.new else { continue };
        let got = async {
            let hash = file.hash()?;
            net::download_max(client, &file.url, &staging(&root, n), Some(&hash), Some(MAX_JAR_BYTES), &|_, _| {}).await
        }
        .await;
        if let Err(e) = got {
            let _ = std::fs::remove_dir_all(&root);
            return Err(e.context(format!("Не удалось скачать {}", step.item.name)));
        }
        done += 1;
        progress(done, total);
    }
    Ok(Ready { steps, root, mc: mc.to_string() })
}

/// Переименования, которые можно вернуть. Лежит на диске и записан раньше каждого шага: смену,
/// оборванную падением или выключением компьютера, `recover` отменит при следующем запуске.
/// Пути — от папки профиля: копия профиля не должна трогать файлы исходного.
#[derive(Serialize, Deserialize, Debug)]
struct Journal {
    /// Версия, на которую переходили: профиль уже на ней — смена удалась.
    mc: String,
    before: ContentIndex,
    moves: Vec<(String, String)>,
}

/// Журнал в работе.
struct Moves<'a> {
    game_dir: &'a Path,
    root: &'a Path,
    journal: Journal,
}

impl Moves<'_> {
    fn rel(&self, path: &Path) -> Result<String> {
        let rel = path.strip_prefix(self.game_dir).context("Файл вне папки профиля")?;
        Ok(rel.to_str().context("Некорректное имя файла")?.replace('\\', "/"))
    }

    fn save(&self) -> Result<()> {
        net::write_atomic(&journal_path(self.root), serde_json::to_string(&self.journal)?.as_bytes())
    }

    fn rename(&mut self, from: &Path, to: &Path) -> Result<()> {
        if std::fs::symlink_metadata(to).is_ok() {
            bail!(ApiError::invalid_input("Файл с таким именем уже существует"));
        }
        self.journal.moves.push((self.rel(from)?, self.rel(to)?));
        self.save()?;
        std::fs::rename(from, to).with_context(|| format!("Не удалось переместить {}", from.display()))
    }
}

fn journal_path(root: &Path) -> PathBuf {
    root.join("journal.json")
}

impl Journal {
    /// `false` — что-то вернуть не удалось: отложенные файлы удалять нельзя.
    fn undo(&self, game_dir: &Path, root: &Path) -> bool {
        let exists = |p: &Path| std::fs::symlink_metadata(p).is_ok();
        let files = self.moves.iter().rev().fold(true, |ok, (from, to)| {
            let (Some(from), Some(to)) = (place(game_dir, root, from), place(game_dir, root, to)) else { return false };
            let done = match (exists(&from), exists(&to)) {
                (false, true) => std::fs::rename(&to, &from).is_ok(),
                // Шаг записан, но не сделан.
                (true, false) => true,
                (true, true) => false,
                // Файла нет нигде: возвращать нечего, ждать тоже.
                (false, false) => true,
            };
            done && ok
        });
        files && (ContentIndex::load(game_dir) == self.before || self.before.save(game_dir).is_ok())
    }
}

/// Путь из журнала: только `mods/<файл>` или `old`/`new` в папке этой же смены.
fn place(game_dir: &Path, root: &Path, rel: &str) -> Option<PathBuf> {
    let parts: Vec<&str> = rel.split('/').collect();
    let (dir, file) = match parts[..] {
        ["mods", file] => (ContentKind::Mod.dir(game_dir), file),
        [".phase", own, sub @ ("old" | "new"), file] if root.file_name().is_some_and(|n| n == own) => (root.join(sub), file),
        _ => return None,
    };
    is_safe_file_name(file).then(|| dir.join(file))
}

/// Отменяет смены версии, оборванные посередине, и убирает их папки. `mc` — версия профиля сейчас.
/// Вызывать только под `backups::begin()`.
pub fn recover(game_dir: &Path, mc: &str) {
    let Ok(Some(phase)) = safe_subdir(game_dir, &[".phase"], false) else { return };
    let Ok(entries) = std::fs::read_dir(&phase) else { return };
    let mut roots: Vec<PathBuf> = entries
        .flatten()
        .filter(|e| e.file_type().is_ok_and(|t| t.is_dir()))
        .filter(|e| {
            let name = e.file_name();
            let digits = name.to_str().and_then(|n| n.strip_prefix(ROOT_PREFIX));
            digits.is_some_and(|d| !d.is_empty() && d.bytes().all(|b| b.is_ascii_digit()))
        })
        .map(|e| e.path())
        .collect();
    // Сначала последняя смена.
    roots.sort();
    for root in roots.into_iter().rev() {
        let clean = match std::fs::read_to_string(journal_path(&root)) {
            Ok(text) => serde_json::from_str::<Journal>(&text).is_ok_and(|j| j.mc == mc || j.undo(game_dir, &root)),
            // Журнала нет: до `mods/` дело не дошло, внутри только скачанное.
            Err(e) => e.kind() == std::io::ErrorKind::NotFound && !root.join("old").exists(),
        };
        if clean {
            let _ = std::fs::remove_dir_all(&root);
        }
    }
}

/// `name.jar`, а если имя занято чужим файлом (или его выключенной копией) — `name-2.jar` и дальше.
fn free_name(dir: &Path, name: &str, taken: impl Fn(&Path, &str) -> bool) -> String {
    let stem = name.strip_suffix(".jar").unwrap_or(name);
    std::iter::once(name.to_string())
        .chain((2..).map(|n| format!("{stem}-{n}.jar")))
        .find(|c| !taken(dir, c))
        .unwrap_or_else(|| name.to_string())
}

fn swap(game_dir: &Path, ready: &Ready, index: &mut ContentIndex, journal: &mut Moves) -> Result<(usize, Vec<String>)> {
    let dir = ContentKind::Mod.dir(game_dir);
    let old_dir = ready.root.join("old");
    std::fs::create_dir_all(&old_dir)?;
    let exists = |p: PathBuf| std::fs::symlink_metadata(p).is_ok();
    let (mut updated, mut disabled) = (0, Vec::new());
    drop_launcher_files(&dir, &old_dir, index, journal)?;
    for (n, step) in ready.steps.iter().enumerate() {
        let file = &step.item.file;
        let old = dir.join(file);
        let key = content::index_key(ContentKind::Mod, file);
        match (step.item.result, &step.new) {
            (Outcome::Keep, _) => {}
            (Outcome::Update, Some((version, new))) => {
                let prev = index.items.remove(&key).unwrap_or_default();
                journal.rename(&old, &old_dir.join(file))?;
                let target = dir.join(&new.filename);
                // Новая версия уже лежит в папке под своим именем: вторая копия не нужна.
                let present = std::fs::read(&target).is_ok_and(|d| new.hash().is_ok_and(|h| net::bytes_match(&d, &h)));
                let name = if present {
                    new.filename.clone()
                } else {
                    free_name(&dir, &new.filename, |d, c| {
                        exists(d.join(c)) || exists(d.join(format!("{c}{DISABLED_SUFFIX}")))
                    })
                };
                if !present {
                    journal.rename(&staging(&ready.root, n), &dir.join(&name))?;
                }
                index.items.entry(content::index_key(ContentKind::Mod, &name)).or_insert(ContentRecord {
                    project_id: Some(version.project_id.clone()),
                    version: step.item.new_version.clone(),
                    ..prev
                });
                updated += 1;
            }
            _ => {
                let name = free_name(&dir, file, |d, c| {
                    exists(d.join(format!("{c}{DISABLED_SUFFIX}"))) || (c != file && exists(d.join(c)))
                });
                journal.rename(&old, &dir.join(format!("{name}{DISABLED_SUFFIX}")))?;
                // Без записи запуск не примет выключенный Fabric API за выбор игрока.
                if let Some(rec) = index.items.remove(&key).filter(|_| !step.supplied) {
                    index.items.insert(content::index_key(ContentKind::Mod, &name), rec);
                }
                disabled.push(step.item.name.clone());
            }
        }
    }
    Ok((updated, disabled))
}

/// Файлы лаунчера (ядро, свой мод, Companion) от прежней версии убираются: запуск поставит их под
/// новую. По `fabric.mod.json` чужую версию не распознать, не все её называют. Выключенное игроком
/// остаётся — по нему новый файл тоже встанет выключенным.
fn drop_launcher_files(dir: &Path, old_dir: &Path, index: &mut ContentIndex, journal: &mut Moves) -> Result<()> {
    let managed: Vec<(String, String)> = index
        .items
        .iter()
        .filter(|(_, r)| r.core)
        .filter_map(|(k, r)| Some((k.strip_prefix("mods/")?.to_string(), r.slug.clone()?)))
        .collect();
    for (base, slug) in managed {
        if !is_safe_file_name(&base) {
            continue;
        }
        let Some((path, enabled)) = content::existing_path(dir, &base) else { continue };
        // `core_disabled` — выключил сам лаунчер, а не игрок.
        if enabled || index.core_disabled.contains(&slug) {
            let name = path.file_name().context("Некорректное имя мода")?.to_os_string();
            journal.rename(&path, &old_dir.join(name))?;
            index.items.remove(&content::index_key(ContentKind::Mod, &base));
        }
    }
    index.core_disabled.clear();
    index.unavailable.clear();
    Ok(())
}

/// Меняет `mods/` и индекс, затем `commit` (запись профиля). Сбой на любом шаге возвращает всё назад.
pub fn apply<T>(game_dir: &Path, ready: Ready, commit: impl FnOnce() -> ApiResult<T>) -> ApiResult<(T, usize, Vec<String>)> {
    // Наборы модов запоминают проект: после смены версии файл называется иначе.
    for step in &ready.steps {
        if let Some((version, _)) = &step.new {
            crate::mod_groups::learn(game_dir, &step.item.file, &version.project_id);
        }
    }
    let _files = content::lock_files();
    let before = ContentIndex::load(game_dir);
    let mut index = before.clone();
    let journal = Journal { mc: ready.mc.clone(), before, moves: Vec::new() };
    let mut moves = Moves { game_dir, root: &ready.root, journal };
    let result: ApiResult<(T, usize, Vec<String>)> = (|| {
        moves.save()?;
        let (updated, disabled) = swap(game_dir, &ready, &mut index, &mut moves)?;
        unpin_all(&mut index);
        if index != moves.journal.before {
            index.save(game_dir)?;
        }
        Ok((commit()?, updated, disabled))
    })();
    match result {
        Err(e) if !moves.journal.undo(game_dir, &ready.root) => Err(ApiError::new(
            ErrorCode::Unknown,
            format!("{}. Часть модов не удалось вернуть на место, они лежат в папке {}", e.message, ready.root.display()),
        )),
        result => {
            let _ = std::fs::remove_dir_all(&ready.root);
            result
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::util::TempDir;

    fn version(project: &str, id: &str, kind: &str, game: &str, file: &str, sha1: &str) -> MrVersion {
        serde_json::from_value(serde_json::json!({
            "id": id, "project_id": project, "version_number": id, "version_type": kind,
            "game_versions": [game], "loaders": ["fabric"],
            "files": [{"url": "https://cdn.modrinth.com/x", "filename": file, "primary": true,
                       "hashes": {"sha1": sha1}}]
        }))
        .unwrap()
    }

    fn jar(id: &str, minecraft: Option<&str>) -> Vec<u8> {
        let depends = minecraft.map(|m| format!(r#"{{"minecraft":"{m}"}}"#)).unwrap_or_else(|| "{}".into());
        fabric_meta::test_jar(&format!(r#"{{"id":"{id}","version":"1","depends":{depends}}}"#))
    }

    fn local(file: &str, sha1: &str, minecraft: Option<&str>) -> Local {
        Local {
            file: file.into(),
            sha1: sha1.into(),
            record: None,
            meta: fabric_meta::read_jar_bytes(&jar("m", minecraft)),
            links: None,
        }
    }

    #[test]
    fn plan_keeps_updates_or_disables() {
        let locals = [
            local("same.jar", "s", None),
            local("new.jar", "n", None),
            local("none.jar", "x", Some(">=1.21")),
            local("beta.jar", "b", None),
            local("mine.jar", "m", Some(">=1.21")),
            local("old.jar", "o", Some("~1.21.1 <1.21.2")),
            local("any.jar", "a", Some("*")),
        ];
        let current: HashMap<String, MrVersion> = [("s", "PS"), ("n", "PN"), ("x", "PX"), ("b", "PB")]
            .map(|(h, p)| (h.to_string(), version(p, "old", "release", "1.21.1", "f.jar", h)))
            .into();
        let candidates: HashMap<String, Vec<MrVersion>> = [
            ("PS", version("PS", "v", "release", "1.21.11", "same.jar", "s")),
            ("PN", version("PN", "2.0", "release", "1.21.11", "new-2.jar", "n2")),
            ("PX", version("PX", "v", "release", "1.20.1", "x.jar", "x2")),
            ("PB", version("PB", "v", "beta", "1.21.11", "b2.jar", "b2")),
        ]
        .map(|(p, v)| (p.to_string(), vec![v]))
        .into();
        let steps = plan(&locals, &current, &candidates, &HashMap::new(), "1.21.11");
        let got: Vec<Outcome> = steps.iter().map(|s| s.item.result).collect();
        use Outcome::{Disable, Keep, Update};
        assert_eq!(got, [Keep, Update, Disable, Disable, Keep, Disable, Disable]);
        assert_eq!(steps[1].item.new_version.as_deref(), Some("2.0"));
        assert!(steps[1].new.is_some() && steps[0].new.is_none());
    }

    #[test]
    fn a_mod_without_its_library_goes_off_too() {
        let with = |file: &str, sha1: &str, id: &str, needs: &[&str]| {
            let deps: Vec<String> = needs.iter().map(|n| format!(r#""{n}":"*""#)).collect();
            let json = format!(r#"{{"id":"{id}","version":"1","depends":{{{}}}}}"#, deps.join(","));
            let meta = fabric_meta::read_jar_bytes(&fabric_meta::test_jar(&json)).unwrap();
            Local { links: Some(Links::new(&meta, &[])), meta: Some(meta), ..local(file, sha1, None) }
        };
        let locals = [
            with("lib.jar", "l", "lib", &["fabric-api"]),
            with("kept.jar", "k", "kept", &["lib"]),
            with("addon.jar", "a", "addon", &["kept"]),
            with("new.jar", "n", "new", &["lib"]),
            with("new2.jar", "w", "new2", &["lib"]),
            with("free.jar", "f", "free", &["fabric-api"]),
        ];
        let current: HashMap<String, MrVersion> =
            [("l", "PL"), ("n", "PN"), ("w", "PW")].map(|(h, p)| (h.to_string(), version(p, "old", "release", "1.21.1", "f.jar", h))).into();
        use Outcome::{Disable, Keep, Update};
        let mut steps = vec![
            step("lib.jar", Disable, None),
            step("kept.jar", Keep, None),
            step("addon.jar", Keep, None),
            // Новой сборке библиотека больше не нужна.
            step("new.jar", Update, Some("n2.jar")),
            step("new2.jar", Update, Some("w2.jar")),
            step("free.jar", Keep, None),
        ];
        let need = serde_json::json!({ "project_id": "PL", "dependency_type": "required" });
        steps[4].new.as_mut().unwrap().0.dependencies.push(serde_json::from_value(need).unwrap());
        disable_orphans(&locals, &current, &mut steps);
        let got: Vec<Outcome> = steps.iter().map(|s| s.item.result).collect();
        assert_eq!(got, [Disable, Disable, Disable, Update, Disable, Keep]);
        assert!(steps[4].new.is_none() && steps[4].item.new_version.is_none());
    }

    #[test]
    fn only_enabled_mods_outside_the_core_are_checked() {
        let d = TempDir::new("vc-local");
        let mods = d.path().join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        for name in ["user.jar", "off.jar.disabled", "core.jar"] {
            std::fs::write(mods.join(name), jar("m", None)).unwrap();
        }
        let mut index = ContentIndex::default();
        index.items.insert("mods/core.jar".into(), ContentRecord { core: true, ..Default::default() });
        index.save(d.path()).unwrap();
        let files: Vec<String> = local_mods(d.path()).into_iter().map(|l| l.file).collect();
        assert_eq!(files, ["user.jar"]);
    }

    fn step(file: &str, result: Outcome, new: Option<&str>) -> Step {
        Step {
            item: VersionChangeItem {
                file: file.into(),
                name: file.into(),
                icon_url: None,
                result,
                new_version: new.map(|_| "2".into()),
            },
            new: new.map(|name| {
                let v = version("P", "2", "release", "1.21.11", name, &net::sha1_hex(b"new"));
                let f = v.files[0].clone();
                (v, f)
            }),
            supplied: false,
        }
    }

    /// `mods/`: обновляемый, несовместимый, выключенный игроком и чужой файл с именем новой версии.
    fn profile() -> (TempDir, PathBuf, Ready) {
        let d = TempDir::new("vc-apply");
        let mods = d.path().join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        for (name, data) in [
            ("a.jar", "old a"),
            ("b.jar", "old b"),
            ("off.jar.disabled", "off"),
            ("a-new.jar", "theirs"),
            ("b.jar.disabled", "their b"),
        ] {
            std::fs::write(mods.join(name), data).unwrap();
        }
        let mut index = ContentIndex::default();
        index.items.insert("mods/a.jar".into(), ContentRecord { name: Some("A".into()), ..Default::default() });
        // Ядро: включённое, выключенное лаунчером (`core = false`) и выключенное игроком.
        for (file, slug) in [("sodium.jar", "sodium"), ("modernfix.jar", "modernfix"), ("lithium.jar", "lithium")] {
            let suffix = if slug == "sodium" { "" } else { DISABLED_SUFFIX };
            std::fs::write(mods.join(format!("{file}{suffix}")), slug).unwrap();
            let rec = ContentRecord { slug: Some(slug.into()), core: true, ..Default::default() };
            index.items.insert(format!("mods/{file}"), rec);
        }
        index.core_disabled.insert("modernfix".into());
        index.save(d.path()).unwrap();
        let ready = Ready {
            steps: vec![step("a.jar", Outcome::Update, Some("a-new.jar")), step("b.jar", Outcome::Disable, None)],
            root: d.path().join(".phase").join("version-change-1"),
            mc: "1.21.11".into(),
        };
        std::fs::create_dir_all(ready.root.join("new")).unwrap();
        std::fs::write(staging(&ready.root, 0), b"new").unwrap();
        (d, mods, ready)
    }

    fn contents(mods: &Path) -> Vec<(String, String)> {
        let mut out: Vec<(String, String)> = std::fs::read_dir(mods)
            .unwrap()
            .flatten()
            .map(|e| (e.file_name().to_string_lossy().to_string(), std::fs::read_to_string(e.path()).unwrap()))
            .collect();
        out.sort();
        out
    }

    #[test]
    fn apply_keeps_foreign_files_and_reports() {
        let (d, mods, ready) = profile();
        let root = ready.root.clone();
        let ((), updated, disabled) = apply(d.path(), ready, || Ok(())).unwrap();
        assert_eq!((updated, disabled), (1, vec!["b.jar".to_string()]));
        let expected = [
            ("a-new-2.jar", "new"),
            ("a-new.jar", "theirs"),
            ("b-2.jar.disabled", "old b"),
            ("b.jar.disabled", "their b"),
            ("lithium.jar.disabled", "lithium"),
            ("off.jar.disabled", "off"),
        ];
        assert_eq!(contents(&mods), expected.map(|(a, b)| (a.to_string(), b.to_string())));
        let index = ContentIndex::load(d.path());
        assert_eq!(index.items["mods/a-new-2.jar"].name.as_deref(), Some("A"));
        assert!(!index.items.contains_key("mods/a.jar") && !root.exists());
        assert!(index.items.contains_key("mods/lithium.jar") && !index.items.contains_key("mods/sodium.jar"));
        assert!(index.core_disabled.is_empty());
    }

    /// Компьютер выключился посреди смены: файлы уже переставлены, профиль ещё на старой версии.
    #[test]
    fn a_change_cut_in_the_middle_is_undone_on_the_next_start() {
        for (now, undone) in [("1.21.1", true), ("1.21.11", false)] {
            let (d, mods, ready) = profile();
            let (files, before) = (contents(&mods), ContentIndex::load(d.path()));
            let root = ready.root.clone();
            let mut index = before.clone();
            let journal = Journal { mc: ready.mc.clone(), before: before.clone(), moves: Vec::new() };
            let mut moves = Moves { game_dir: d.path(), root: &root, journal };
            moves.save().unwrap();
            swap(d.path(), &ready, &mut index, &mut moves).unwrap();
            index.save(d.path()).unwrap();
            // Последний шаг записан, но не сделан.
            moves.journal.moves.push(("mods/off.jar.disabled".into(), ".phase/version-change-1/old/off.jar.disabled".into()));
            moves.save().unwrap();
            recover(d.path(), now);
            assert_eq!(contents(&mods) == files, undone, "{now}");
            assert_eq!(ContentIndex::load(d.path()) == before, undone);
            assert!(!root.exists());
        }
    }

    #[test]
    fn recovery_leaves_strange_folders_alone() {
        let d = TempDir::new("vc-recover");
        let phase = d.path().join(".phase");
        let dir = |n: &str| phase.join(n);
        for n in ["version-change-1/new", "version-change-2/old", "version-change-x/new", "version-change-3"] {
            std::fs::create_dir_all(dir(n)).unwrap();
        }
        // Журнал с путём наружу не исполняется.
        let bad = r#"{"mc":"9","before":{},"moves":[["../out.jar","mods/a.jar"]]}"#;
        std::fs::write(dir("version-change-3/journal.json"), bad).unwrap();
        recover(d.path(), "1.21.1");
        assert!(!dir("version-change-1").exists(), "только скачанное");
        assert!(dir("version-change-2").exists() && dir("version-change-x").exists() && dir("version-change-3").exists());
        assert!(!d.path().join("../out.jar").exists());
    }

    #[test]
    fn the_players_old_fabric_api_does_not_stop_a_new_one() {
        let (d, mods, mut ready) = profile();
        ready.steps[1].supplied = true;
        let mut index = ContentIndex::load(d.path());
        index.items.insert("mods/b.jar".into(), ContentRecord { slug: Some("fabric-api".into()), ..Default::default() });
        index.save(d.path()).unwrap();
        apply(d.path(), ready, || Ok(())).unwrap();
        assert!(mods.join("b-2.jar.disabled").exists());
        assert!(ContentIndex::load(d.path()).find(ContentKind::Mod, Some("fabric-api"), None).is_none());
    }

    #[test]
    fn failure_rolls_everything_back() {
        for broken_download in [false, true] {
            let (d, mods, mut ready) = profile();
            let (files, index) = (contents(&mods), ContentIndex::load(d.path()));
            if broken_download {
                // Сбой посреди подмены: второй новый файл пропал.
                ready.steps[1] = step("b.jar", Outcome::Update, Some("c.jar"));
            }
            let failed = apply::<()>(d.path(), ready, || Err(ApiError::invalid_input("профиль не записан")));
            assert!(failed.is_err());
            assert_eq!(contents(&mods), files);
            assert_eq!(ContentIndex::load(d.path()), index);
        }
    }

    #[test]
    fn a_version_change_reports_and_removes_pins() {
        for fail in [false, true] {
            let (d, _mods, ready) = profile();
            let mut index = ContentIndex::load(d.path());
            index.items.get_mut("mods/a.jar").unwrap().pinned = true;
            index.items.insert("mods/off.jar".into(), ContentRecord { pinned: true, ..Default::default() });
            index.save(d.path()).unwrap();
            assert_eq!(pinned_names(d.path()), ["A", "off"]);
            let done = apply(d.path(), ready, || if fail { Err(ApiError::invalid_input("нет")) } else { Ok(()) });
            let after = ContentIndex::load(d.path());
            if fail {
                assert!(done.is_err() && after == index);
            } else {
                assert!(done.is_ok() && after.items.values().all(|r| !r.pinned));
                assert!(!after.items.contains_key("mods/off.jar"));
            }
        }
    }
}
