//! Ядро оптимизации: моды Modrinth под версию профиля, свой мод `phase-core*.jar`.

use crate::content::{
    self, drop_other_versions, existing_path, index_key, ContentIndex, ContentKind, ContentRecord,
    DISABLED_SUFFIX,
};
use crate::error::{ApiError, ErrorCode};
use crate::fabric_meta::{self, FabricMeta};
use crate::net;
use crate::profiles::FpsPreset;
use crate::progress::Reporter;
use anyhow::{Context, Result};
use futures::stream::{self, StreamExt};
use serde::Serialize;
use std::collections::{HashMap, HashSet};
use std::path::{Path, PathBuf};

pub const LOCAL_MOD_SLUG: &str = "phase-core";
pub const FABRIC_API_SLUG: &str = "fabric-api";
pub const COMPANION_SLUG: &str = "phase-companion";
const STAGE: &str = "mods";

/// slug, название
pub const CORE_MODS: &[(&str, &str)] = &[
    ("fabric-api", "Fabric API"),
    ("sodium", "Sodium"),
    ("sodium-extra", "Sodium Extra"),
    ("reeses-sodium-options", "Reese's Sodium Options"),
    ("lithium", "Lithium"),
    ("immediatelyfast", "ImmediatelyFast"),
    ("ferrite-core", "FerriteCore"),
    ("entityculling", "Entity Culling"),
    ("moreculling", "More Culling"),
    ("modernfix", "ModernFix"),
    ("dynamic-fps", "Dynamic FPS"),
    ("fastquit", "Fast Quit"),
    ("iris", "Iris Shaders"),
];

/// Моды, которым нужен Sodium. Вместе с ним это «семья»: её ставим только совместимой связкой,
/// потому что они требуют конкретную версию Sodium в своём `fabric.mod.json`.
const NEEDS_SODIUM: &[&str] = &["sodium-extra", "reeses-sodium-options", "iris"];
const SODIUM_SLUG: &str = "sodium";
const PRESET_ONLY_SLUG: &str = "iris";
/// Сколько последних версий каждого мода ядра пробуем.
const FAMILY_DEPTH: usize = 6;
const MAX_JAR_BYTES: u64 = 64 << 20;
/// Моды-библиотеки, без которых моды ядра не стартуют и которые не входят в само ядро
/// (More Culling и Fast Quit требуют Cloth Config).
const LIBRARIES: &[&str] = &["cloth-config"];
/// Прежняя запись jar мода: по правилам Fabric это «1.21.1 и новее в ветке 1.21», но мод
/// собран только под 1.21.1 и на 1.21.2+ роняет игру.
const LEGACY_MOD_RANGE: &str = "~1.21.1";

#[derive(Serialize, Debug, Clone, Copy, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum CoreState {
    Installed,
    Missing,
    Disabled,
    Unavailable,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct CoreModStatus {
    pub slug: String,
    pub name: String,
    pub state: CoreState,
    pub version: Option<String>,
    pub preset_only: Option<FpsPreset>,
}

pub fn preset_only(slug: &str) -> Option<FpsPreset> {
    (slug == PRESET_ONLY_SLUG).then_some(FpsPreset::Shaders)
}

/// Статус ядра без сети.
pub fn status(game_dir: &Path, _preset: FpsPreset) -> Vec<CoreModStatus> {
    let index = ContentIndex::load(game_dir);
    let dir = ContentKind::Mod.dir(game_dir);
    CORE_MODS
        .iter()
        .map(|(slug, name)| {
            let found = index.find(ContentKind::Mod, Some(slug), None);
            let on_disk = found
                .as_ref()
                .and_then(|(base, rec)| existing_path(&dir, base).map(|(_, enabled)| (enabled, rec.version.clone())));
            let (state, version) = match on_disk {
                Some((true, v)) => (CoreState::Installed, v),
                Some((false, v)) => (CoreState::Disabled, v),
                None if index.unavailable.contains(*slug) => (CoreState::Unavailable, None),
                None => (CoreState::Missing, None),
            };
            CoreModStatus {
                slug: slug.to_string(),
                name: name.to_string(),
                state,
                version,
                preset_only: preset_only(slug),
            }
        })
        .collect()
}

fn core_name(slug: &str) -> Option<String> {
    CORE_MODS.iter().find(|(s, _)| *s == slug).map(|(_, n)| n.to_string())
}

/// Приводит файл к состоянию «включён/выключен».
pub fn set_file_state(dir: &Path, base: &str, enabled: bool) -> std::io::Result<()> {
    let on = dir.join(base);
    let off = dir.join(format!("{base}{DISABLED_SUFFIX}"));
    if enabled {
        if off.exists() && !on.exists() {
            std::fs::rename(&off, &on)?;
        }
    } else if on.exists() {
        if off.exists() {
            std::fs::remove_file(&off)?;
        }
        std::fs::rename(&on, &off)?;
    }
    Ok(())
}

/// Кладёт файл версии в `dir` в «включённом» виде: берёт выключенную копию с тем же хэшем,
/// уже скачанные при подборе семьи байты или скачивает.
async fn ensure_file(
    client: &reqwest::Client,
    dir: &Path,
    file: &content::MrFile,
    fetched: &HashMap<String, Vec<u8>>,
) -> Result<()> {
    let hash = file.hash()?;
    let on = dir.join(&file.filename);
    if net::file_matches(&on, &hash).await {
        return Ok(());
    }
    let off = dir.join(format!("{}{DISABLED_SUFFIX}", file.filename));
    if !on.exists() && net::file_matches(&off, &hash).await {
        std::fs::rename(&off, &on)?;
        return Ok(());
    }
    let _ = std::fs::remove_file(&off);
    if let Some(data) = fetched.get(&file.filename).filter(|d| net::bytes_match(d, &hash)) {
        return net::write_atomic(&on, data);
    }
    net::download(client, &file.url, &on, Some(&hash), &|_, _| {}).await
}

// ---------- файлы игрока ----------

/// Файл игрока под именем нашего: его нет в индексе и содержимое не то, что ставим мы.
/// Такой не перезаписываем и не удаляем, в том числе выключенный (`.disabled`).
pub(crate) fn player_file(index: &ContentIndex, dir: &Path, name: &str, ours: impl Fn(&[u8]) -> bool) -> Option<String> {
    if index.record(ContentKind::Mod, name).is_some_and(|r| !r.is_players()) {
        return None;
    }
    [name.to_string(), format!("{name}{DISABLED_SUFFIX}")].into_iter().find(|n| {
        let p = dir.join(n);
        p.exists() && !std::fs::read(&p).is_ok_and(|d| ours(&d))
    })
}

pub(crate) fn kept_message(file: &str, what: &str) -> String {
    format!("Файл mods/{file} ваш — он оставлен, {what} не установлен")
}

/// Файл игрока занял место новой версии: наша старая рядом с тем же id мода уронила бы запуск.
pub(crate) fn yield_to_player(game_dir: &Path, index: &mut ContentIndex, slug: &str, theirs: &str) {
    let dir = ContentKind::Mod.dir(game_dir);
    if theirs.ends_with(DISABLED_SUFFIX) {
        return;
    }
    let Some(id) = fabric_meta::read_jar(&dir.join(theirs)).map(|m| m.id) else {
        return;
    };
    let duplicate = index
        .find(ContentKind::Mod, Some(slug), None)
        .and_then(|(base, _)| existing_path(&dir, &base))
        .and_then(|(p, _)| fabric_meta::read_jar(&p))
        .is_some_and(|m| m.id == id);
    if duplicate {
        drop_other_versions(game_dir, ContentKind::Mod, index, Some(slug), None, theirs);
    }
}

fn player_copy_of(index: &ContentIndex, dir: &Path, file: &content::MrFile) -> Option<String> {
    let hash = file.hash().ok()?;
    player_file(index, dir, &file.filename, |d| net::bytes_match(d, &hash))
}

/// Управляемый мод со слагом `slug` выключен игроком: новый файл тоже ставится выключенным.
pub(crate) fn managed_disabled(index: &ContentIndex, dir: &Path, slug: &str) -> bool {
    index
        .find(ContentKind::Mod, Some(slug), None)
        .and_then(|(base, _)| existing_path(dir, &base))
        .is_some_and(|(_, enabled)| !enabled)
}

type Resolved = (content::MrVersion, content::MrFile);

/// Закреплённый мод ядра, чей файл на месте и подходит игре `mc`: его имя. Такой не обновляется.
fn pinned_file(index: &ContentIndex, dir: &Path, slug: &str, mc: &str) -> Option<String> {
    let (base, rec) = index.find(ContentKind::Mod, Some(slug), None)?;
    let (path, _) = existing_path(dir, &base).filter(|_| rec.pinned)?;
    fabric_meta::read_jar(&path).is_none_or(|m| supports_game(&m, mc)).then_some(base)
}

fn has_local_copy(index: &ContentIndex, dir: &Path, slug: &str) -> bool {
    index
        .find(ContentKind::Mod, Some(slug), None)
        .map(|(base, _)| existing_path(dir, &base).is_some())
        .unwrap_or(false)
}

/// Последние версии мода под игру `mc`, лучшая — первой; пустым список не бывает.
async fn candidates(client: &reqwest::Client, slug: &str, mc: &str) -> Result<Vec<Resolved>> {
    let versions = content::fetch_versions(client, slug, ContentKind::Mod, mc).await?;
    let list: Vec<Resolved> = content::suitable_versions(&versions, ContentKind::Mod, mc)
        .into_iter()
        .take(FAMILY_DEPTH)
        .map(|(v, f)| (v.clone(), f.clone()))
        .collect();
    anyhow::ensure!(!list.is_empty(), "нет версии под Fabric {mc}");
    Ok(list)
}

// ---------- семья Sodium ----------

fn in_family(slug: &str) -> bool {
    slug == SODIUM_SLUG || NEEDS_SODIUM.contains(&slug)
}

/// Источник `fabric.mod.json` для кандидатов: слаг и номер версии в списке кандидатов.
trait MetaLookup {
    async fn meta(&mut self, slug: &str, idx: usize) -> Option<FabricMeta>;
}

/// Выбранная связка: номер версии Sodium и номера версий зависимых (`None` — под эту версию
/// Sodium совместимой нет).
#[derive(Debug, PartialEq)]
struct FamilyPick {
    sodium: usize,
    deps: Vec<Option<usize>>,
}

/// Самый свежий Sodium, под который нашлись все зависимые (у каждого — самая свежая совместимая
/// версия). Если такого нет — Sodium, под который нашлось больше всего зависимых, при равенстве свежее.
async fn pick_family(sodium_count: usize, deps: &[(&str, usize)], src: &mut impl MetaLookup) -> Option<FamilyPick> {
    let mut best: Option<(usize, FamilyPick)> = None;
    for si in 0..sodium_count {
        let Some(sodium) = src.meta(SODIUM_SLUG, si).await else {
            continue;
        };
        let mut accepted: Vec<FabricMeta> = vec![sodium];
        let mut chosen: Vec<Option<usize>> = Vec::with_capacity(deps.len());
        for (slug, count) in deps {
            let mut found = None;
            for di in 0..*count {
                let Some(m) = src.meta(slug, di).await else {
                    continue;
                };
                if accepted.iter().all(|a| fabric_meta::conflict(a, &m).is_none()) {
                    accepted.push(m);
                    found = Some(di);
                    break;
                }
            }
            chosen.push(found);
        }
        let fits = chosen.iter().flatten().count();
        if best.as_ref().is_none_or(|(b, _)| fits > *b) {
            best = Some((fits, FamilyPick { sodium: si, deps: chosen }));
        }
        if fits == deps.len() {
            break;
        }
    }
    best.map(|(_, p)| p)
}

/// Остальные моды ядра Sodium не требуют, но могут его не принимать (More Culling 1.0.11 — Sodium 0.6.13):
/// самая свежая версия, которая уживается с уже выбранными. Метаданные последней не прочитались — берём
/// её без проверки, решит Fabric Loader.
async fn pick_beside(slug: &str, count: usize, accepted: &mut Vec<FabricMeta>, src: &mut impl MetaLookup) -> Option<usize> {
    for i in 0..count {
        match src.meta(slug, i).await {
            Some(m) if accepted.iter().all(|a| fabric_meta::conflict(a, &m).is_none()) => {
                accepted.push(m);
                return Some(i);
            }
            None if i == 0 => return Some(0),
            _ => {}
        }
    }
    None
}

/// `fabric.mod.json` кандидатов с Modrinth: кэш по id версии, локальная копия с тем же хэшем
/// или загрузка jar в память (байты потом идут в `ensure_file`, второй раз не качаем).
struct ModrinthMeta<'a> {
    client: &'a reqwest::Client,
    cache_dir: &'a Path,
    mods_dir: &'a Path,
    cands: HashMap<String, Vec<Resolved>>,
    known: HashMap<String, Option<FabricMeta>>,
    fetched: HashMap<String, Vec<u8>>,
}

impl ModrinthMeta<'_> {
    fn cache_path(&self, version_id: &str) -> Option<PathBuf> {
        content::is_modrinth_id(version_id).then(|| self.cache_dir.join("modmeta").join(format!("{version_id}.json")))
    }

    async fn load(&mut self, v: &content::MrVersion, f: &content::MrFile) -> Option<FabricMeta> {
        let cache = self.cache_path(&v.id);
        if let Some(m) = cache
            .as_ref()
            .and_then(|p| std::fs::read(p).ok())
            .and_then(|d| serde_json::from_slice::<FabricMeta>(&d).ok())
        {
            return Some(m);
        }
        let hash = f.hash().ok()?;
        let mut meta = None;
        for name in [f.filename.clone(), format!("{}{DISABLED_SUFFIX}", f.filename)] {
            let p = self.mods_dir.join(name);
            if net::file_matches(&p, &hash).await {
                meta = fabric_meta::read_jar(&p);
                break;
            }
        }
        if meta.is_none() {
            let data = net::get_bytes_max(self.client, &f.url, MAX_JAR_BYTES).await.ok()?;
            if !net::bytes_match(&data, &hash) {
                return None;
            }
            meta = fabric_meta::read_jar_bytes(&data);
            self.fetched.insert(f.filename.clone(), data);
        }
        let meta = meta?;
        if let Some(p) = cache {
            if let (Some(parent), Ok(json)) = (p.parent(), serde_json::to_vec(&meta)) {
                let _ = std::fs::create_dir_all(parent);
                let _ = net::write_atomic(&p, &json);
            }
        }
        Some(meta)
    }
}

impl MetaLookup for ModrinthMeta<'_> {
    async fn meta(&mut self, slug: &str, idx: usize) -> Option<FabricMeta> {
        let (v, f) = self.cands.get(slug)?.get(idx)?.clone();
        if let Some(m) = self.known.get(&v.id) {
            return m.clone();
        }
        let m = self.load(&v, &f).await;
        self.known.insert(v.id.clone(), m.clone());
        m
    }
}

/// Подбирает совместимые версии семьи Sodium. Ошибка у слага — версии нет (сеть или нет
/// совместимой). Вторым — прочитанные метаданные и уже скачанные jar.
async fn resolve_family<'a>(
    client: &'a reqwest::Client,
    cache_dir: &'a Path,
    mods_dir: &'a Path,
    slugs: &[String],
    mc: &str,
    pinned: HashMap<String, FabricMeta>,
) -> (HashMap<String, Result<Resolved>>, ModrinthMeta<'a>) {
    let lists: Vec<(String, Result<Vec<Resolved>>)> = stream::iter(slugs.to_vec())
        .map(|slug| async move {
            let r = candidates(client, &slug, mc).await;
            (slug, r)
        })
        .buffer_unordered(4)
        .collect()
        .await;
    let mut out: HashMap<String, Result<Resolved>> = HashMap::new();
    let mut cands: HashMap<String, Vec<Resolved>> = HashMap::new();
    for (slug, r) in lists {
        match r {
            Ok(list) => {
                cands.insert(slug, list);
            }
            Err(e) => {
                out.insert(slug, Err(e));
            }
        }
    }
    let mut src = ModrinthMeta {
        client,
        cache_dir,
        mods_dir,
        cands,
        known: HashMap::new(),
        fetched: HashMap::new(),
    };
    if !src.cands.contains_key(SODIUM_SLUG) {
        for slug in slugs {
            out.entry(slug.clone()).or_insert_with(|| Err(anyhow::anyhow!("Sodium недоступен")));
        }
        return (out, src);
    }
    // Закреплённый слаг не перебирается: на диске остаётся его файл, и остальные подбираются по метаданным этого файла,
    // а запись с Modrinth служит только ключом, под которым эти метаданные лежат.
    for (slug, meta) in pinned {
        if let Some(list) = src.cands.get_mut(&slug) {
            list.truncate(1);
            src.known.insert(list[0].0.id.clone(), Some(meta));
        }
    }
    let sodium_count = src.cands[SODIUM_SLUG].len();
    let deps: Vec<(String, usize)> = CORE_MODS
        .iter()
        .map(|(s, _)| *s)
        .filter(|s| *s != SODIUM_SLUG)
        .filter_map(|s| src.cands.get(s).map(|c| (s.to_string(), c.len())))
        .collect();
    let dep_refs: Vec<(&str, usize)> = deps.iter().map(|(s, n)| (s.as_str(), *n)).collect();
    match pick_family(sodium_count, &dep_refs, &mut src).await {
        Some(pick) => {
            let sodium = src.cands[SODIUM_SLUG][pick.sodium].clone();
            let label = src
                .known
                .get(&sodium.0.id)
                .and_then(|m| m.as_ref().map(|m| m.version.clone()))
                .unwrap_or_else(|| sodium.0.version_number.clone());
            out.insert(SODIUM_SLUG.to_string(), Ok(sodium));
            for ((slug, _), idx) in deps.iter().zip(pick.deps) {
                let r = match idx {
                    Some(i) => Ok(src.cands[slug][i].clone()),
                    None => Err(anyhow::anyhow!("нет версии, совместимой с Sodium {label}")),
                };
                out.insert(slug.clone(), r);
            }
        }
        None => {
            for slug in slugs {
                out.entry(slug.clone())
                    .or_insert_with(|| Err(anyhow::anyhow!("не удалось проверить совместимость с Sodium")));
            }
        }
    }
    (out, src)
}

/// Выключает (`.disabled`) включённые моды ядра, которые на диске не уживаются с Sodium или
/// друг с другом, чтобы Fabric Loader не остановил запуск. Возвращает слаг и причину.
fn guard_family_on_disk(index: &ContentIndex, dir: &Path) -> Vec<(String, String)> {
    let enabled = |slug: &str| -> Option<(String, PathBuf)> {
        let (base, _) = index.find(ContentKind::Mod, Some(slug), None)?;
        match existing_path(dir, &base) {
            Some((p, true)) => Some((base, p)),
            _ => None,
        }
    };
    let mut accepted: Vec<FabricMeta> = Vec::new();
    match enabled(SODIUM_SLUG) {
        Some((_, p)) => match fabric_meta::read_jar(&p) {
            Some(m) => accepted.push(m),
            // Не прочитали Sodium — не судим, решит сам Fabric Loader.
            None => return Vec::new(),
        },
        // Свой Sodium игрока (не из индекса) тоже Sodium.
        None => accepted.extend(mod_metas(dir, true).into_iter().find(|m| m.id == SODIUM_SLUG)),
    }
    let mut off = Vec::new();
    // Сначала дополнения Sodium, потом остальные: им Sodium не обязателен.
    let others = CORE_MODS.iter().map(|(s, _)| *s).filter(|s| *s != FABRIC_API_SLUG && !in_family(s));
    let no_sodium = accepted.is_empty();
    for slug in NEEDS_SODIUM.iter().copied().chain(others) {
        let Some((base, path)) = enabled(slug) else {
            continue;
        };
        let reason = if no_sodium && in_family(slug) {
            Some("Sodium не включён".to_string())
        } else {
            match fabric_meta::read_jar(&path) {
                Some(m) => {
                    let r = accepted.iter().find_map(|a| fabric_meta::conflict(a, &m));
                    if r.is_none() {
                        accepted.push(m);
                    }
                    r
                }
                None => None,
            }
        };
        if let Some(reason) = reason {
            if set_file_state(dir, &base, false).is_ok() {
                off.push((slug.to_string(), reason));
            }
        }
    }
    off
}

// ---------- библиотеки модов ядра ----------

struct Library {
    version: String,
    file_name: String,
    data: Vec<u8>,
}

/// Откуда берётся обязательная зависимость по id проекта.
trait LibrarySource {
    async fn fetch(&mut self, project_id: &str) -> Result<Library>;
}

struct ModrinthLibrary<'a> {
    client: &'a reqwest::Client,
    mc: &'a str,
}

impl LibrarySource for ModrinthLibrary<'_> {
    async fn fetch(&mut self, project_id: &str) -> Result<Library> {
        let mc = self.mc;
        let versions = content::fetch_versions(self.client, project_id, ContentKind::Mod, mc).await?;
        let (v, f) = content::pick_version(&versions, ContentKind::Mod, mc)
            .ok_or_else(|| anyhow::anyhow!("нет версии под Fabric {mc}"))?;
        let data = net::get_bytes_max(self.client, &f.url, MAX_JAR_BYTES).await?;
        if !net::bytes_match(&data, &f.hash()?) {
            anyhow::bail!("файл повреждён при загрузке");
        }
        Ok(Library {
            version: v.version_number.clone(),
            file_name: f.filename.clone(),
            data,
        })
    }
}

/// Проект уже есть в `mods/` (включённый или выключенный игроком).
fn has_project(index: &ContentIndex, dir: &Path, project_id: &str) -> bool {
    index.items.iter().any(|(key, r)| {
        r.project_id.as_deref() == Some(project_id)
            && key.strip_prefix("mods/").is_some_and(|base| existing_path(dir, base).is_some())
    })
}

/// `fabric.mod.json` всех jar в `mods/`; `enabled_only` — без `.disabled`.
fn mod_metas(dir: &Path, enabled_only: bool) -> Vec<FabricMeta> {
    let Ok(entries) = std::fs::read_dir(dir) else {
        return Vec::new();
    };
    entries
        .flatten()
        .filter(|e| {
            let name = e.file_name().to_string_lossy().to_string();
            let name = if enabled_only { name.as_str() } else { content::base_name(&name) };
            name.ends_with(".jar")
        })
        .filter_map(|e| fabric_meta::read_jar(&e.path()))
        .collect()
}

/// Доставляет обязательные зависимости версии мода ядра, которых в папке нет. `failed` помнит
/// первую ошибку по проекту на время одного sync: второй мод не ждёт ту же загрузку заново.
async fn ensure_deps(
    src: &mut impl LibrarySource,
    dir: &Path,
    index: &mut ContentIndex,
    required: &[String],
    core_projects: &HashSet<String>,
    failed: &mut HashMap<String, String>,
) -> Result<()> {
    for pid in required {
        if core_projects.contains(pid) || has_project(index, dir, pid) {
            continue;
        }
        if let Some(e) = failed.get(pid) {
            anyhow::bail!("{e}");
        }
        let lib = match src.fetch(pid).await {
            Ok(lib) => lib,
            Err(e) => {
                failed.insert(pid.clone(), format!("{e:#}"));
                return Err(e);
            }
        };
        // Игрок мог положить ту же библиотеку сам — второй копии не нужно.
        let id = fabric_meta::read_jar_bytes(&lib.data).map(|m| m.id);
        if id.is_some_and(|id| mod_metas(dir, false).iter().any(|m| m.id == id)) {
            continue;
        }
        if let Some(theirs) = player_file(index, dir, &lib.file_name, |d| d == lib.data) {
            let message = kept_message(&theirs, "библиотека");
            failed.insert(pid.clone(), message.clone());
            anyhow::bail!("{message}");
        }
        net::write_atomic(&dir.join(&lib.file_name), &lib.data)?;
        index.items.insert(
            index_key(ContentKind::Mod, &lib.file_name),
            ContentRecord {
                project_id: Some(pid.clone()),
                version: Some(lib.version).filter(|s| !s.is_empty()),
                ..Default::default()
            },
        );
    }
    Ok(())
}

/// Библиотека, вложенная в сам jar мода (`META-INF/jars/`).
fn bundles(jar: &Path, id: &str) -> bool {
    let prefix = format!("META-INF/jars/{id}");
    std::fs::File::open(jar)
        .ok()
        .and_then(|f| zip::ZipArchive::new(f).ok())
        .is_some_and(|z| z.file_names().any(|n| n.is_ok_and(|n| n.starts_with(&prefix))))
}

/// Почему мод ядра нельзя оставить: библиотеки нет вовсе или стоит не та версия.
#[derive(Debug, PartialEq)]
struct LibraryProblem {
    slug: String,
    library: &'static str,
    /// Версия, которая лежит в `mods/`, но моду не подходит.
    found: Option<String>,
}

impl LibraryProblem {
    fn describe(&self) -> String {
        match &self.found {
            Some(v) => format!("библиотека {} версии {v} ему не подходит", self.library),
            None => format!("нет библиотеки {}", self.library),
        }
    }
}

/// Выключает (`.disabled`) моды ядра, для которых на диске нет подходящей библиотеки, чтобы
/// Fabric Loader не остановил запуск.
fn guard_libraries(index: &ContentIndex, dir: &Path) -> Vec<LibraryProblem> {
    let present = mod_metas(dir, true);
    let mut off = Vec::new();
    for (slug, _) in CORE_MODS {
        let Some((base, _)) = index.find(ContentKind::Mod, Some(slug), None) else {
            continue;
        };
        let Some((path, true)) = existing_path(dir, &base) else {
            continue;
        };
        let Some(meta) = fabric_meta::read_jar(&path) else {
            continue;
        };
        let problem = LIBRARIES.iter().copied().find_map(|library| {
            let alts = meta.depends.get(library)?;
            let installed: Vec<&FabricMeta> = present.iter().filter(|m| m.answers_to(library)).collect();
            let fits = installed.iter().any(|m| fabric_meta::matches_any(&m.version, alts));
            (!fits && !bundles(&path, library)).then(|| LibraryProblem {
                slug: slug.to_string(),
                library,
                found: installed.first().map(|m| m.version.clone()),
            })
        });
        if let Some(problem) = problem {
            if set_file_state(dir, &base, false).is_ok() {
                off.push(problem);
            }
        }
    }
    off
}

/// Синхронизирует ядро. Возвращает предупреждения. Фатальна только недоступность `fabric-api`
/// без локальной копии.
pub async fn sync(
    client: &reqwest::Client,
    game_dir: &Path,
    cache_dir: &Path,
    mc: &str,
    preset: FpsPreset,
    rep: &dyn Reporter,
) -> Result<Vec<String>> {
    let dir = ContentKind::Mod.dir(game_dir);
    std::fs::create_dir_all(&dir).context("Не удалось создать папку модов")?;
    let mut index = ContentIndex::load(game_dir);
    let shaders = preset == FpsPreset::Shaders;
    let total = CORE_MODS.len() as u64 + 2;
    rep.report(STAGE, 0, total, "Проверяем моды");

    let (family, plain): (Vec<String>, Vec<String>) = CORE_MODS
        .iter()
        .filter(|(s, _)| *s != PRESET_ONLY_SLUG || shaders)
        .map(|(s, _)| s.to_string())
        .partition(|s| in_family(s));
    // Семья Sodium — совместимая связка; остальные — самая свежая версия, которая с ней уживается.
    let plain: Vec<(String, Result<Vec<Resolved>>)> = stream::iter(plain)
        .map(|slug| async move {
            let r = candidates(client, &slug, mc).await;
            (slug, r)
        })
        .buffer_unordered(6)
        .collect()
        .await;
    let pinned_family: HashMap<String, FabricMeta> = family
        .iter()
        .filter_map(|slug| {
            let base = pinned_file(&index, &dir, slug, mc)?;
            let (path, _) = existing_path(&dir, &base)?;
            Some((slug.clone(), fabric_meta::read_jar(&path)?))
        })
        .collect();
    let (mut resolved, mut source) = resolve_family(client, cache_dir, &dir, &family, mc, pinned_family).await;
    let mut accepted: Vec<FabricMeta> =
        resolved.values().flatten().filter_map(|(v, _)| source.known.get(&v.id).cloned().flatten()).collect();
    for (slug, list) in plain {
        match list {
            Ok(list) => {
                source.cands.insert(slug, list);
            }
            Err(e) => {
                resolved.insert(slug, Err(e));
            }
        }
    }
    let core_projects: HashSet<String> =
        source.cands.values().filter_map(|list| list.first().map(|(v, _)| v.project_id.clone())).collect();
    let mut libraries = ModrinthLibrary { client, mc };
    let mut failed_libraries: HashMap<String, String> = HashMap::new();
    let mut library_errors: HashMap<&str, String> = HashMap::new();

    let mut warnings = Vec::new();
    let mut sodium_unavailable = false;
    for (i, (slug, _)) in CORE_MODS.iter().enumerate() {
        let slug = *slug;
        rep.report(STAGE, i as u64 + 1, total, &format!("Моды: {}", core_name(slug).unwrap_or_default()));
        if NEEDS_SODIUM.contains(&slug) && sodium_unavailable {
            if !has_local_copy(&index, &dir, slug) {
                index.unavailable.insert(slug.to_string());
            }
            warnings.push(format!("Мод {slug} пропущен: Sodium недоступен"));
            continue;
        }
        if index.core_disabled.contains(slug) {
            // Ядро выключали переключателем профиля — возвращаем файл.
            if let Some((base, _)) = index.find(ContentKind::Mod, Some(slug), None) {
                set_file_state(&dir, &base, true)?;
            }
        }
        let existing = index
            .find(ContentKind::Mod, Some(slug), None)
            .and_then(|(base, _)| existing_path(&dir, &base).map(|(_, en)| (base, en)));
        if slug == PRESET_ONLY_SLUG && !shaders {
            if let Some((base, _)) = &existing {
                set_file_state(&dir, base, false)?;
            }
            continue;
        }
        let want_enabled = if slug == PRESET_ONLY_SLUG {
            true
        } else {
            existing.as_ref().map(|(_, en)| *en).unwrap_or(true)
        };
        if let Some(base) = pinned_file(&index, &dir, slug, mc) {
            set_file_state(&dir, &base, want_enabled)?;
            index.unavailable.remove(slug);
            continue;
        }
        if let Some(count) = source.cands.get(slug).map(Vec::len).filter(|_| !in_family(slug)) {
            let before = accepted.len();
            let pick = pick_beside(slug, count, &mut accepted, &mut source).await;
            if !want_enabled {
                // Выключенный мод никому не мешает: остальные с ним не сверяем.
                accepted.truncate(before);
            }
            let r = match pick {
                Some(i) => Ok(source.cands[slug][i].clone()),
                None => Err(anyhow::anyhow!("нет версии, совместимой с остальными модами ядра")),
            };
            resolved.insert(slug.to_string(), r);
        }
        if let Some(Ok((_, file))) = resolved.get(slug) {
            if let Some(theirs) = player_copy_of(&index, &dir, file) {
                yield_to_player(game_dir, &mut index, slug, &theirs);
                index.unavailable.remove(slug);
                warnings.push(kept_message(&theirs, &format!("мод {}", core_name(slug).unwrap_or_default())));
                continue;
            }
        }
        let outcome: Result<()> = match resolved.remove(slug) {
            Some(Ok((version, file))) => {
                let r: Result<()> = async {
                    ensure_file(client, &dir, &file, &source.fetched).await?;
                    set_file_state(&dir, &file.filename, want_enabled)?;
                    if want_enabled {
                        // Неудача не отменяет мод: если библиотеки так и нет, его выключит проверка ниже.
                        let required = content::required_deps(&version);
                        let done = ensure_deps(
                            &mut libraries,
                            &dir,
                            &mut index,
                            &required,
                            &core_projects,
                            &mut failed_libraries,
                        )
                        .await;
                        if let Err(e) = done {
                            library_errors.insert(slug, format!("{e:#}"));
                        }
                    }
                    drop_other_versions(game_dir, ContentKind::Mod, &mut index, Some(slug), None, &file.filename);
                    index.items.insert(
                        index_key(ContentKind::Mod, &file.filename),
                        ContentRecord {
                            project_id: Some(version.project_id.clone()).filter(|s| !s.is_empty()),
                            slug: Some(slug.to_string()),
                            name: core_name(slug),
                            version: Some(version.version_number.clone()).filter(|s| !s.is_empty()),
                            icon_url: None,
                            core: true,
                            pinned: false,
                        },
                    );
                    Ok(())
                }
                .await;
                r
            }
            Some(Err(e)) => Err(e),
            None => Ok(()),
        };
        match outcome {
            Ok(()) => {
                index.unavailable.remove(slug);
            }
            Err(e) => {
                if has_local_copy(&index, &dir, slug) {
                    index.unavailable.remove(slug);
                    warnings.push(format!("Мод {slug} не обновлён: {e:#}"));
                } else {
                    index.unavailable.insert(slug.to_string());
                    if slug == "sodium" {
                        sodium_unavailable = true;
                    }
                    if slug == "fabric-api" {
                        index.save(game_dir)?;
                        let msg = format!("Не удалось получить Fabric API для Minecraft {mc}: {e:#}");
                        let code = if matches!(
                            e.downcast_ref::<ApiError>().map(|a| a.code),
                            Some(ErrorCode::Network)
                        ) {
                            ErrorCode::Network
                        } else {
                            ErrorCode::Launch
                        };
                        return Err(ApiError::new(code, msg).into());
                    }
                    warnings.push(format!("Мод {slug} недоступен, запуск продолжится без него: {e:#}"));
                }
            }
        }
    }
    index.core_disabled.clear();
    // Выключенное здесь — не выбор игрока: следующий sync включит и проверит заново.
    for (slug, reason) in guard_family_on_disk(&index, &dir) {
        let name = core_name(&slug).unwrap_or_else(|| slug.clone());
        warnings.push(format!("Мод {name} выключен на этот запуск: {reason}"));
        index.core_disabled.insert(slug);
    }
    for problem in guard_libraries(&index, &dir) {
        let slug = problem.slug.as_str();
        let name = core_name(slug).unwrap_or_else(|| slug.to_string());
        let cause = library_errors.remove(slug).map(|e| format!(" ({e})")).unwrap_or_default();
        warnings.push(format!("Мод {name} выключен на этот запуск: {}{cause}", problem.describe()));
        index.core_disabled.insert(problem.slug);
    }
    for (slug, e) in library_errors {
        let name = core_name(slug).unwrap_or_else(|| slug.to_string());
        warnings.push(format!("Мод {name}: зависимость не поставлена: {e}"));
    }
    index.save(game_dir)?;
    rep.report(STAGE, total - 1, total, "Моды готовы");
    Ok(warnings)
}

/// Выключает (`.disabled`, без удаления) установленные моды ядра, кроме Fabric API.
pub fn disable_core(game_dir: &Path) -> Result<()> {
    let mut index = ContentIndex::load(game_dir);
    let dir = ContentKind::Mod.dir(game_dir);
    let mut changed = false;
    for (slug, _) in CORE_MODS.iter().filter(|(s, _)| *s != FABRIC_API_SLUG) {
        let Some((base, _)) = index.find(ContentKind::Mod, Some(slug), None) else {
            continue;
        };
        if let Some((_, true)) = existing_path(&dir, &base) {
            set_file_state(&dir, &base, false)?;
            index.core_disabled.insert(slug.to_string());
            changed = true;
        }
    }
    if changed {
        index.save(game_dir)?;
    }
    Ok(())
}

/// Есть ли включённый Fabric API (по индексу или по имени файла).
pub fn has_fabric_api(game_dir: &Path) -> bool {
    let dir = ContentKind::Mod.dir(game_dir);
    let index = ContentIndex::load(game_dir);
    if let Some((base, _)) = index.find(ContentKind::Mod, Some(FABRIC_API_SLUG), None) {
        if matches!(existing_path(&dir, &base), Some((_, true))) {
            return true;
        }
    }
    std::fs::read_dir(&dir)
        .map(|rd| {
            rd.flatten().any(|e| {
                let n = e.file_name().to_string_lossy().to_lowercase();
                n.starts_with("fabric-api") && n.ends_with(".jar")
            })
        })
        .unwrap_or(false)
}

/// Для профиля без ядра: ставит только Fabric API (нужен всем и моду Phase Core), если его нет.
pub async fn sync_fabric_api(
    client: &reqwest::Client,
    game_dir: &Path,
    mc: &str,
    rep: &dyn Reporter,
) -> Result<Vec<String>> {
    if has_fabric_api(game_dir) {
        return Ok(Vec::new());
    }
    let dir = ContentKind::Mod.dir(game_dir);
    std::fs::create_dir_all(&dir).context("Не удалось создать папку модов")?;
    // Закреплённый Fabric API только включаем: без него моды не запустятся.
    if let Some(base) = pinned_file(&ContentIndex::load(game_dir), &dir, FABRIC_API_SLUG, mc) {
        set_file_state(&dir, &base, true)?;
        return Ok(Vec::new());
    }
    rep.report(STAGE, 0, 1, "Моды: Fabric API");
    let resolved = candidates(client, FABRIC_API_SLUG, mc).await.map(|mut list| list.swap_remove(0));
    if let Ok((_, file)) = &resolved {
        if let Some(theirs) = player_copy_of(&ContentIndex::load(game_dir), &dir, file) {
            return Ok(vec![kept_message(&theirs, "Fabric API")]);
        }
    }
    let outcome: Result<Resolved> = async {
        let (version, file) = resolved?;
        ensure_file(client, &dir, &file, &HashMap::new()).await?;
        set_file_state(&dir, &file.filename, true)?;
        Ok((version, file))
    }
    .await;
    match outcome {
        Ok((version, file)) => {
            let mut index = ContentIndex::load(game_dir);
            drop_other_versions(game_dir, ContentKind::Mod, &mut index, Some(FABRIC_API_SLUG), None, &file.filename);
            index.items.insert(
                index_key(ContentKind::Mod, &file.filename),
                ContentRecord {
                    project_id: Some(version.project_id.clone()).filter(|s| !s.is_empty()),
                    slug: Some(FABRIC_API_SLUG.to_string()),
                    name: core_name(FABRIC_API_SLUG),
                    version: Some(version.version_number.clone()).filter(|s| !s.is_empty()),
                    icon_url: None,
                    core: true,
                    pinned: false,
                },
            );
            index.unavailable.remove(FABRIC_API_SLUG);
            index.save(game_dir)?;
            Ok(Vec::new())
        }
        Err(e) => {
            let code = if matches!(e.downcast_ref::<ApiError>().map(|a| a.code), Some(ErrorCode::Network)) {
                ErrorCode::Network
            } else {
                ErrorCode::Launch
            };
            Err(ApiError::new(code, format!("Не удалось получить Fabric API для Minecraft {mc}: {e:#}")).into())
        }
    }
}

// ---------- свой мод ----------

fn local_mod_dir() -> Option<PathBuf> {
    if cfg!(debug_assertions) {
        Some(Path::new(env!("CARGO_MANIFEST_DIR")).join("../../mod/build/libs"))
    } else {
        std::env::current_exe()
            .ok()
            .and_then(|p| p.parent().map(Path::to_path_buf))
    }
}

struct LocalMod {
    path: PathBuf,
    modified: std::time::SystemTime,
    meta: FabricMeta,
}

/// Все jar мода Phase Core в папке (`phase-core*.jar` без `-sources`/`-dev`).
fn local_mods(dir: &Path) -> Vec<LocalMod> {
    let Ok(entries) = std::fs::read_dir(dir) else {
        return Vec::new();
    };
    entries
        .flatten()
        .filter_map(|entry| {
            let name = entry.file_name().to_string_lossy().to_lowercase();
            if !name.starts_with("phase-core")
                || !name.ends_with(".jar")
                || name.contains("-sources")
                || name.contains("-dev")
            {
                return None;
            }
            let path = entry.path();
            let meta = fabric_meta::read_jar(&path).filter(|m| m.id == LOCAL_MOD_SLUG)?;
            let modified = entry
                .metadata()
                .and_then(|m| m.modified())
                .unwrap_or(std::time::UNIX_EPOCH);
            Some(LocalMod { path, modified, meta })
        })
        .collect()
}

/// Годится ли мод для игры `mc` по `depends.minecraft` из его `fabric.mod.json`.
fn supports_game(meta: &FabricMeta, mc: &str) -> bool {
    match meta.depends.get("minecraft") {
        Some(alts) => alts.iter().any(|p| match p.as_str() {
            LEGACY_MOD_RANGE => mc == crate::mc::DEFAULT_MC_VERSION,
            p => fabric_meta::matches(mc, p),
        }),
        None => true,
    }
}

/// Самый новый подходящий под `mc` jar: по версии мода, при равных — по дате файла. Рядом с лаунчером может лежать
/// мод прошлой версии, если её ставили поверх.
pub fn find_local_mod(dir: &Path, mc: &str) -> Option<PathBuf> {
    local_mods(dir)
        .into_iter()
        .filter(|m| supports_game(&m.meta, mc))
        .max_by(|a, b| fabric_meta::compare(&a.meta.version, &b.meta.version).then(a.modified.cmp(&b.modified)))
        .map(|m| m.path)
}

/// Проверка «есть ли мод под версию» по jar рядом с лаунчером; папка читается один раз.
pub fn local_mod_support() -> impl Fn(&str) -> bool {
    let mods = local_mod_dir().map(|d| local_mods(&d)).unwrap_or_default();
    move |mc| mods.iter().any(|m| supports_game(&m.meta, mc))
}

/// Копирует свой мод в `mods/`. `Ok(false)` — под эту версию мода нет.
pub fn sync_local_mod(game_dir: &Path, mc: &str) -> Result<bool> {
    let Some(src) = local_mod_dir().and_then(|d| find_local_mod(&d, mc)) else {
        remove_incompatible_local_mod(game_dir, mc)?;
        return Ok(false);
    };
    install_local_mod(game_dir, &src)?;
    Ok(true)
}

/// Убирает ранее поставленный мод, который не подходит профилю и уронил бы запуск. Выключенный
/// не трогает: он не грузится, а выбор игрока остаётся.
fn remove_incompatible_local_mod(game_dir: &Path, mc: &str) -> Result<()> {
    let index = ContentIndex::load(game_dir);
    let Some((base, _)) = index.find(ContentKind::Mod, Some(LOCAL_MOD_SLUG), None) else {
        return Ok(());
    };
    let installed = existing_path(&ContentKind::Mod.dir(game_dir), &base);
    let wrong = installed
        .filter(|(_, enabled)| *enabled)
        .and_then(|(path, _)| fabric_meta::read_jar(&path))
        .is_some_and(|m| !supports_game(&m, mc));
    if wrong {
        remove_managed(game_dir, LOCAL_MOD_SLUG)?;
    }
    Ok(())
}

pub fn install_local_mod(game_dir: &Path, src: &Path) -> Result<()> {
    let name = src
        .file_name()
        .map(|n| n.to_string_lossy().to_string())
        .filter(|n| crate::paths::is_safe_file_name(n))
        .ok_or_else(|| anyhow::anyhow!("Некорректное имя мода Phase Core"))?;
    let dir = ContentKind::Mod.dir(game_dir);
    let data = std::fs::read(src).context("Не удалось прочитать мод Phase Core")?;
    let mut index = ContentIndex::load(game_dir);
    if let Some(theirs) = player_file(&index, &dir, &name, |d| d == data) {
        yield_to_player(game_dir, &mut index, LOCAL_MOD_SLUG, &theirs);
        index.save(game_dir)?;
        anyhow::bail!("{}", kept_message(&theirs, "мод из лаунчера"));
    }
    let dest = dir.join(&name);
    let off = dir.join(format!("{name}{DISABLED_SUFFIX}"));
    // Выключенную пользователем копию не включаем обратно.
    let disabled = !dest.exists() && (off.exists() || managed_disabled(&index, &dir, LOCAL_MOD_SLUG));
    let target = if disabled { off } else { dest };
    let same = std::fs::read(&target).map(|d| d == data).unwrap_or(false);
    if !same {
        net::write_atomic(&target, &data)?;
    }
    drop_other_versions(game_dir, ContentKind::Mod, &mut index, Some(LOCAL_MOD_SLUG), None, &name);
    index.items.insert(
        index_key(ContentKind::Mod, &name),
        ContentRecord {
            slug: Some(LOCAL_MOD_SLUG.into()),
            name: Some("Phase Core".into()),
            version: None,
            core: true,
            ..Default::default()
        },
    );
    index.save(game_dir)
}

/// Убирает управляемый файл по слагу (например, Companion при `companion = false`).
pub fn remove_managed(game_dir: &Path, slug: &str) -> Result<()> {
    let mut index = ContentIndex::load(game_dir);
    let dir = ContentKind::Mod.dir(game_dir);
    let keys: Vec<String> = index
        .items
        .iter()
        .filter(|(k, r)| k.starts_with("mods/") && r.slug.as_deref() == Some(slug))
        .map(|(k, _)| k.clone())
        .collect();
    if keys.is_empty() {
        return Ok(());
    }
    for key in keys {
        let base = &key["mods/".len()..];
        if let Some((p, _)) = existing_path(&dir, base) {
            let _ = content::remove_path(&p);
        }
        index.items.remove(&key);
    }
    index.save(game_dir)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::util::TempDir;

    #[test]
    fn core_list_matches_contract() {
        let slugs: Vec<_> = CORE_MODS.iter().map(|(s, _)| *s).collect();
        for s in [
            "fabric-api", "sodium", "sodium-extra", "reeses-sodium-options", "lithium",
            "immediatelyfast", "ferrite-core", "entityculling", "moreculling", "modernfix",
            "dynamic-fps", "fastquit", "iris",
        ] {
            assert!(slugs.contains(&s), "{s}");
        }
        assert_eq!(slugs.len(), 13);
        assert_eq!(preset_only("iris"), Some(FpsPreset::Shaders));
        assert_eq!(preset_only("sodium"), None);
    }

    #[test]
    fn status_reflects_disk_and_index() {
        let d = TempDir::new("core");
        let mods = d.path().join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        std::fs::write(mods.join("sodium-0.6.jar"), b"x").unwrap();
        std::fs::write(mods.join("iris-1.8.jar.disabled"), b"x").unwrap();
        let mut idx = ContentIndex::default();
        for (slug, file, ver) in [("sodium", "sodium-0.6.jar", "0.6"), ("iris", "iris-1.8.jar", "1.8")] {
            idx.items.insert(
                index_key(ContentKind::Mod, file),
                ContentRecord {
                    slug: Some(slug.into()),
                    version: Some(ver.into()),
                    core: true,
                    ..Default::default()
                },
            );
        }
        idx.unavailable.insert("lithium".into());
        idx.save(d.path()).unwrap();
        let st = status(d.path(), FpsPreset::Balanced);
        assert_eq!(st.len(), 13);
        let get = |slug: &str| st.iter().find(|s| s.slug == slug).unwrap();
        assert_eq!(get("sodium").state, CoreState::Installed);
        assert_eq!(get("sodium").version.as_deref(), Some("0.6"));
        assert_eq!(get("iris").state, CoreState::Disabled);
        assert_eq!(get("iris").preset_only, Some(FpsPreset::Shaders));
        assert_eq!(get("lithium").state, CoreState::Unavailable);
        assert_eq!(get("fabric-api").state, CoreState::Missing);
        let v = serde_json::to_value(get("iris")).unwrap();
        assert_eq!(v["state"], "disabled");
        assert_eq!(v["presetOnly"], "shaders");
        assert!(serde_json::to_value(get("sodium")).unwrap()["presetOnly"].is_null());
    }

    #[test]
    fn disable_core_keeps_fabric_api_and_sync_flag() {
        let d = TempDir::new("disable");
        let mods = d.path().join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        let mut idx = ContentIndex::default();
        for (slug, file) in [
            ("fabric-api", "fabric-api-1.jar"),
            ("sodium", "sodium-1.jar"),
            ("lithium", "lithium-1.jar"),
        ] {
            std::fs::write(mods.join(file), b"x").unwrap();
            idx.items.insert(
                index_key(ContentKind::Mod, file),
                ContentRecord {
                    slug: Some(slug.into()),
                    core: true,
                    ..Default::default()
                },
            );
        }
        std::fs::write(mods.join("other.jar"), b"x").unwrap();
        idx.save(d.path()).unwrap();
        assert!(has_fabric_api(d.path()));
        disable_core(d.path()).unwrap();
        assert!(mods.join("fabric-api-1.jar").is_file());
        assert!(mods.join("other.jar").is_file());
        assert!(mods.join("sodium-1.jar.disabled").is_file());
        assert!(mods.join("lithium-1.jar.disabled").is_file());
        let idx = ContentIndex::load(d.path());
        assert!(idx.core_disabled.contains("sodium") && !idx.core_disabled.contains("fabric-api"));
        let st = status(d.path(), FpsPreset::Balanced);
        assert_eq!(st.iter().find(|s| s.slug == "sodium").unwrap().state, CoreState::Disabled);
        // Повторный вызов ничего не ломает.
        disable_core(d.path()).unwrap();
        assert!(mods.join("sodium-1.jar.disabled").is_file());
    }

    #[test]
    fn fabric_api_detection_by_file_name() {
        let d = TempDir::new("fapi");
        assert!(!has_fabric_api(d.path()));
        std::fs::create_dir_all(d.path().join("mods")).unwrap();
        std::fs::write(d.path().join("mods/fabric-api-0.100.jar.disabled"), b"x").unwrap();
        assert!(!has_fabric_api(d.path()));
        std::fs::write(d.path().join("mods/Fabric-API-0.100.jar"), b"x").unwrap();
        assert!(has_fabric_api(d.path()));
    }

    struct FakeMeta {
        metas: HashMap<String, Vec<Option<FabricMeta>>>,
        asked: Vec<(String, usize)>,
    }

    impl MetaLookup for FakeMeta {
        async fn meta(&mut self, slug: &str, idx: usize) -> Option<FabricMeta> {
            self.asked.push((slug.to_string(), idx));
            self.metas.get(slug)?.get(idx)?.clone()
        }
    }

    fn m(id: &str, version: &str, sodium: Option<&str>) -> Option<FabricMeta> {
        let mut meta = FabricMeta { id: id.into(), version: version.into(), ..Default::default() };
        if let Some(p) = sodium {
            meta.depends.insert("sodium".into(), vec![p.into()]);
        }
        Some(meta)
    }

    fn fake(list: Vec<(&str, Vec<Option<FabricMeta>>)>) -> FakeMeta {
        FakeMeta { metas: list.into_iter().map(|(s, v)| (s.to_string(), v)).collect(), asked: Vec::new() }
    }

    fn deps_of(f: &FakeMeta) -> Vec<(&'static str, usize)> {
        ["sodium-extra", "reeses-sodium-options", "iris"]
            .into_iter()
            .filter_map(|s| f.metas.get(s).map(|v| (s, v.len())))
            .collect()
    }

    #[test]
    fn family_steps_back_to_a_sodium_every_addon_accepts() {
        // Как на Modrinth 2026-12-08: Sodium Extra 0.9.7 требует 0.8.15, Reese's 2.2.7 — ровно 0.8.14.
        let mut f = fake(vec![
            ("sodium", vec![m("sodium", "0.8.15+mc1.21.1", None), m("sodium", "0.8.14+mc1.21.1", None)]),
            (
                "sodium-extra",
                vec![
                    m("sodium-extra", "0.9.7+mc1.21.1", Some("0.8.15+mc1.21.1")),
                    m("sodium-extra", "0.9.6+mc1.21.1", Some("0.8.14+mc1.21.1")),
                ],
            ),
            ("reeses-sodium-options", vec![m("reeses-sodium-options", "2.2.7+mc1.21.1", Some("=0.8.14+mc1.21.1"))]),
            ("iris", vec![m("iris", "1.8.14-beta.1+mc1.21.1", Some("0.8.x"))]),
        ]);
        let deps = deps_of(&f);
        let pick = futures::executor::block_on(pick_family(2, &deps, &mut f)).unwrap();
        assert_eq!(pick, FamilyPick { sodium: 1, deps: vec![Some(1), Some(0), Some(0)] });
    }

    #[test]
    fn family_takes_newest_when_everything_fits() {
        let mut f = fake(vec![
            ("sodium", vec![m("sodium", "0.8.15", None), m("sodium", "0.8.14", None)]),
            ("sodium-extra", vec![m("sodium-extra", "0.9.7", Some("0.8.15"))]),
            ("reeses-sodium-options", vec![m("reeses-sodium-options", "2.2.8", Some(">=0.8.15"))]),
        ]);
        let deps = deps_of(&f);
        let pick = futures::executor::block_on(pick_family(2, &deps, &mut f)).unwrap();
        assert_eq!(pick, FamilyPick { sodium: 0, deps: vec![Some(0), Some(0)] });
        assert!(!f.asked.contains(&("sodium".to_string(), 1)), "старый Sodium не нужен");
    }

    #[test]
    fn family_keeps_most_addons_when_no_full_set_exists() {
        let mut f = fake(vec![
            ("sodium", vec![None, m("sodium", "0.8.15", None), m("sodium", "0.8.14", None)]),
            ("sodium-extra", vec![m("sodium-extra", "0.9.7", Some("0.8.15")), None]),
            ("reeses-sodium-options", vec![m("reeses-sodium-options", "2.3", Some("0.9.0"))]),
        ]);
        let deps = deps_of(&f);
        let pick = futures::executor::block_on(pick_family(3, &deps, &mut f)).unwrap();
        // Нечитаемый кандидат пропущен; при равенстве (1 из 2) остаётся более свежий Sodium.
        assert_eq!(pick, FamilyPick { sodium: 1, deps: vec![Some(0), None] });
        let mut empty = fake(vec![("sodium", vec![None])]);
        assert!(futures::executor::block_on(pick_family(1, &[], &mut empty)).is_none());
    }

    #[test]
    fn a_core_mod_steps_back_to_a_version_that_accepts_sodium() {
        // Как на Modrinth 2027-01-01 для 1.21: More Culling 1.0.11 не принимает Sodium 0.6.13 и старше.
        let culling = |version: &str, breaks: &str| {
            fabric_meta::parse_json(&format!(r#"{{"id":"moreculling","version":"{version}","breaks":{{"sodium":"{breaks}"}}}}"#))
        };
        let sodium = || m("sodium", "0.6.13+mc1.21.1", None).unwrap();
        let run = |list: Vec<Option<FabricMeta>>, accepted: &mut Vec<FabricMeta>| {
            let n = list.len();
            let mut f = fake(vec![("moreculling", list)]);
            futures::executor::block_on(pick_beside("moreculling", n, accepted, &mut f))
        };
        let mut accepted = vec![sodium()];
        assert_eq!(run(vec![culling("1.0.11", "<=0.6.13"), culling("1.0.6", "<=0.5.8")], &mut accepted), Some(1));
        assert_eq!(accepted.len(), 2, "следующие моды сверяются и с этим");
        assert_eq!(run(vec![culling("1.0.11", "<=0.6.13")], &mut vec![sodium()]), None);
        assert_eq!(run(vec![culling("1.0.11", "<=0.6.13")], &mut Vec::new()), Some(0), "без Sodium мешать нечему");
        // Последнюю прочитать не вышло — ставим её, как раньше; о старых без метаданных не судим.
        assert_eq!(run(vec![None, culling("1.0.6", "<=0.5.8")], &mut vec![sodium()]), Some(0));
        assert_eq!(run(vec![culling("1.0.11", "<=0.6.13"), None], &mut vec![sodium()]), None);
    }

    #[test]
    fn guard_disables_addons_that_do_not_fit_sodium_on_disk() {
        let d = TempDir::new("family");
        let mods = d.path().join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        let mut idx = ContentIndex::default();
        for (slug, file, json) in [
            ("sodium", "sodium-0.8.15.jar", r#"{"id":"sodium","name":"Sodium","version":"0.8.15+mc1.21.1"}"#),
            ("sodium-extra", "extra-0.9.7.jar", r#"{"id":"sodium-extra","version":"0.9.7","depends":{"sodium":"0.8.15+mc1.21.1"}}"#),
            (
                "reeses-sodium-options",
                "rso-2.2.7.jar",
                r#"{"id":"reeses-sodium-options","name":"Reese's Sodium Options","version":"2.2.7","depends":{"sodium":"=0.8.14+mc1.21.1"}}"#,
            ),
            ("iris", "iris.jar.disabled", r#"{"id":"iris","version":"1.0","depends":{"sodium":"0.6.x"}}"#),
        ] {
            std::fs::write(mods.join(file), fabric_meta::test_jar(json)).unwrap();
            idx.items.insert(
                index_key(ContentKind::Mod, file),
                ContentRecord { slug: Some(slug.into()), core: true, ..Default::default() },
            );
        }
        let off = guard_family_on_disk(&idx, &mods);
        assert_eq!(off.len(), 1, "{off:?}");
        assert_eq!(off[0].0, "reeses-sodium-options");
        assert!(off[0].1.contains("требует Sodium =0.8.14"), "{}", off[0].1);
        assert!(mods.join("rso-2.2.7.jar.disabled").is_file());
        assert!(mods.join("extra-0.9.7.jar").is_file());
        assert!(mods.join("iris.jar.disabled").is_file());
        // Без включённого Sodium зависимые тоже выключаются.
        set_file_state(&mods, "sodium-0.8.15.jar", false).unwrap();
        let off = guard_family_on_disk(&idx, &mods);
        assert_eq!(off.iter().map(|o| o.0.as_str()).collect::<Vec<_>>(), ["sodium-extra"]);
        assert!(mods.join("extra-0.9.7.jar.disabled").is_file());
    }

    #[test]
    fn guard_disables_a_core_mod_that_refuses_sodium_on_disk() {
        let d = TempDir::new("beside");
        let mods = d.path().join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        let mut idx = ContentIndex::default();
        for (slug, file, json) in [
            ("sodium", "sodium.jar", r#"{"id":"sodium","name":"Sodium","version":"0.6.13+mc1.21.1"}"#),
            ("moreculling", "culling.jar", r#"{"id":"moreculling","name":"More Culling","version":"1.0.11","breaks":{"sodium":"<=0.6.13"}}"#),
            ("lithium", "lithium.jar", r#"{"id":"lithium","version":"0.15.2"}"#),
        ] {
            std::fs::write(mods.join(file), fabric_meta::test_jar(json)).unwrap();
            idx.items.insert(
                index_key(ContentKind::Mod, file),
                ContentRecord { slug: Some(slug.into()), core: true, ..Default::default() },
            );
        }
        let off = guard_family_on_disk(&idx, &mods);
        assert_eq!(off, [("moreculling".to_string(), "More Culling 1.0.11 несовместим с Sodium 0.6.13+mc1.21.1".to_string())]);
        assert!(mods.join("culling.jar.disabled").is_file() && mods.join("lithium.jar").is_file());
        // Без Sodium мешать нечему: мод остаётся включённым.
        set_file_state(&mods, "culling.jar", true).unwrap();
        set_file_state(&mods, "sodium.jar", false).unwrap();
        assert!(guard_family_on_disk(&idx, &mods).is_empty());
    }

    struct FakeLibrary(Option<Vec<u8>>, u32);

    impl LibrarySource for FakeLibrary {
        async fn fetch(&mut self, _: &str) -> Result<Library> {
            self.1 += 1;
            let data = self.0.clone().ok_or_else(|| anyhow::anyhow!("нет сети"))?;
            Ok(Library { version: "15.0.140".into(), file_name: "cloth-config.jar".into(), data })
        }
    }

    /// `mods/` с двумя модами, требующими Cloth Config, и одним без зависимостей.
    fn needs_cloth() -> (TempDir, PathBuf, ContentIndex) {
        let d = TempDir::new("libs");
        let mods = d.path().join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        let mut idx = ContentIndex::default();
        for (slug, depends) in [("moreculling", r#"{"cloth-config":">=15.0.0"}"#), ("fastquit", r#"{"cloth-config":"*"}"#), ("lithium", "{}")] {
            let file = format!("{slug}.jar");
            let json = format!(r#"{{"id":"{slug}","version":"1","depends":{depends}}}"#);
            std::fs::write(mods.join(&file), fabric_meta::test_jar(&json)).unwrap();
            idx.items.insert(
                index_key(ContentKind::Mod, &file),
                ContentRecord { slug: Some(slug.into()), core: true, ..Default::default() },
            );
        }
        (d, mods, idx)
    }

    fn deliver(src: &mut FakeLibrary, mods: &Path, idx: &mut ContentIndex) -> Result<()> {
        let required = ["9s6osm5g".to_string(), "P7dR8mSH".to_string()];
        let core: HashSet<String> = ["P7dR8mSH".to_string()].into();
        let mut failed = HashMap::new();
        futures::executor::block_on(ensure_deps(src, mods, idx, &required, &core, &mut failed))
    }

    #[test]
    fn required_library_is_delivered_once() {
        let (_d, mods, mut idx) = needs_cloth();
        let mut src = FakeLibrary(Some(fabric_meta::test_jar(r#"{"id":"cloth-config","version":"15.0.140"}"#)), 0);
        deliver(&mut src, &mods, &mut idx).unwrap();
        deliver(&mut src, &mods, &mut idx).unwrap();
        assert_eq!(src.1, 1, "основной мод ядра не запрашивается, библиотека — один раз");
        assert!(mods.join("cloth-config.jar").is_file());
        let rec = idx.record(ContentKind::Mod, "cloth-config.jar").unwrap();
        assert!(!rec.core && rec.project_id.as_deref() == Some("9s6osm5g"));
        assert!(guard_libraries(&idx, &mods).is_empty());
        assert!(mods.join("moreculling.jar").is_file() && mods.join("fastquit.jar").is_file());
    }

    #[test]
    fn mods_without_their_library_are_switched_off() {
        let (_d, mods, mut idx) = needs_cloth();
        assert!(deliver(&mut FakeLibrary(None, 0), &mods, &mut idx).is_err());
        let off = guard_libraries(&idx, &mods);
        let slugs: Vec<&str> = off.iter().map(|o| o.slug.as_str()).collect();
        assert_eq!(off[0].describe(), "нет библиотеки cloth-config");
        assert_eq!(slugs, ["moreculling", "fastquit"]);
        assert!(mods.join("moreculling.jar.disabled").is_file() && mods.join("fastquit.jar.disabled").is_file());
        assert!(mods.join("lithium.jar").is_file());
    }

    #[test]
    fn failed_library_is_not_fetched_again() {
        let (_d, mods, mut idx) = needs_cloth();
        let (mut src, mut failed) = (FakeLibrary(None, 0), HashMap::new());
        let required = ["9s6osm5g".to_string()];
        for _ in 0..2 {
            let r = futures::executor::block_on(ensure_deps(
                &mut src, &mods, &mut idx, &required, &HashSet::new(), &mut failed,
            ));
            assert!(r.unwrap_err().to_string().contains("нет сети"));
        }
        assert_eq!(src.1, 1);
    }

    #[test]
    fn wrong_library_version_is_named() {
        let (_d, mods, idx) = needs_cloth();
        std::fs::write(mods.join("cloth.jar"), fabric_meta::test_jar(r#"{"id":"cloth-config","version":"6.2.62"}"#)).unwrap();
        let off = guard_libraries(&idx, &mods);
        assert_eq!(off.len(), 1, "Fast Quit подходит любая версия: {off:?}");
        assert_eq!(off[0].describe(), "библиотека cloth-config версии 6.2.62 ему не подходит");
    }

    #[test]
    fn player_file_with_our_name_is_recognised() {
        let d = TempDir::new("own");
        let mut idx = ContentIndex::default();
        let ours = |data: &[u8]| data == b"ours";
        assert_eq!(player_file(&idx, d.path(), "a.jar", ours), None);
        std::fs::write(d.path().join("a.jar"), b"ours").unwrap();
        assert_eq!(player_file(&idx, d.path(), "a.jar", ours), None);
        std::fs::write(d.path().join("a.jar"), b"theirs").unwrap();
        assert_eq!(player_file(&idx, d.path(), "a.jar", ours).as_deref(), Some("a.jar"));
        std::fs::rename(d.path().join("a.jar"), d.path().join("a.jar.disabled")).unwrap();
        assert_eq!(player_file(&idx, d.path(), "a.jar", ours).as_deref(), Some("a.jar.disabled"));
        idx.items.insert(index_key(ContentKind::Mod, "a.jar"), ContentRecord::default());
        assert_eq!(player_file(&idx, d.path(), "a.jar", ours), None);
        // Закрепление не делает файл игрока нашим.
        let pin = ContentRecord { pinned: true, ..Default::default() };
        idx.items.insert(index_key(ContentKind::Mod, "a.jar"), pin);
        assert_eq!(player_file(&idx, d.path(), "a.jar", ours).as_deref(), Some("a.jar.disabled"));
        // Брошенный игроком файл записан с названием, но остаётся его.
        let dropped = ContentRecord { name: Some("A".into()), version: Some("1".into()), ..Default::default() };
        idx.items.insert(index_key(ContentKind::Mod, "a.jar"), dropped);
        assert_eq!(player_file(&idx, d.path(), "a.jar", ours).as_deref(), Some("a.jar.disabled"));
    }

    #[test]
    fn local_mod_leaves_the_players_file_alone() {
        let (src, game) = (TempDir::new("src"), TempDir::new("game"));
        let jar = src.path().join("phase-core-0.5.3.jar");
        std::fs::write(&jar, phase_jar("1.21.1")).unwrap();
        let mods = game.path().join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        for name in ["phase-core-0.5.3.jar", "phase-core-0.5.3.jar.disabled"] {
            std::fs::write(mods.join(name), b"theirs").unwrap();
            let e = install_local_mod(game.path(), &jar).unwrap_err();
            assert!(e.to_string().contains(name), "{e}");
            assert_eq!(std::fs::read(mods.join(name)).unwrap(), b"theirs");
            assert_eq!(std::fs::read_dir(&mods).unwrap().count(), 1);
            assert!(ContentIndex::load(game.path()).items.is_empty());
            std::fs::remove_file(mods.join(name)).unwrap();
        }
    }

    /// Профиль до индекса (v0.1): файлы из старого манифеста наши и после чтения статуса.
    #[test]
    fn files_of_a_profile_without_an_index_stay_ours() {
        let (src, game) = (TempDir::new("src"), TempDir::new("game"));
        let jar = src.path().join("phase-core-0.5.3.jar");
        std::fs::write(&jar, phase_jar("1.21.1")).unwrap();
        let mods = game.path().join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        std::fs::write(mods.join("phase-core-0.5.3.jar"), b"older build").unwrap();
        std::fs::write(
            mods.join(".phase-managed.json"),
            r#"{"mods":{"phase-core":{"filename":"phase-core-0.5.3.jar","sha1":"x","version":"local"}}}"#,
        )
        .unwrap();
        status(game.path(), FpsPreset::Balanced);
        install_local_mod(game.path(), &jar).unwrap();
        assert_eq!(std::fs::read(mods.join("phase-core-0.5.3.jar")).unwrap(), phase_jar("1.21.1"));
    }

    #[test]
    fn library_does_not_overwrite_the_players_file() {
        let (_d, mods, mut idx) = needs_cloth();
        std::fs::write(mods.join("cloth-config.jar"), b"theirs").unwrap();
        let mut src = FakeLibrary(Some(fabric_meta::test_jar(r#"{"id":"cloth-config","version":"15.0.140"}"#)), 0);
        let e = deliver(&mut src, &mods, &mut idx).unwrap_err();
        assert!(e.to_string().contains("mods/cloth-config.jar"), "{e}");
        assert_eq!(std::fs::read(mods.join("cloth-config.jar")).unwrap(), b"theirs");
        assert!(idx.record(ContentKind::Mod, "cloth-config.jar").is_none());
    }

    /// Свой Sodium игрока под новым именем: наш старый убирается, дополнения остаются включены.
    #[test]
    fn players_sodium_replaces_ours_without_breaking_addons() {
        let game = TempDir::new("yield");
        let mods = game.path().join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        let mut idx = ContentIndex::default();
        for (file, slug, id) in [("sodium-old.jar", "sodium", "sodium"), ("extra.jar", "sodium-extra", "sodium-extra")] {
            let json = format!(r#"{{"id":"{id}","version":"0.6.0"}}"#);
            std::fs::write(mods.join(file), fabric_meta::test_jar(&json)).unwrap();
            idx.items.insert(
                index_key(ContentKind::Mod, file),
                ContentRecord { slug: Some(slug.into()), core: true, ..Default::default() },
            );
        }
        std::fs::write(mods.join("sodium-new.jar"), fabric_meta::test_jar(r#"{"id":"sodium","version":"0.6.1"}"#)).unwrap();
        yield_to_player(game.path(), &mut idx, "sodium", "sodium-new.jar");
        assert!(!mods.join("sodium-old.jar").exists());
        assert!(mods.join("sodium-new.jar").is_file());
        assert!(guard_family_on_disk(&idx, &mods).is_empty());
    }

    #[test]
    fn disabled_launcher_mod_survives_a_version_without_it() {
        let (src, game) = (TempDir::new("src"), TempDir::new("game"));
        let jar = src.path().join("phase-core-0.5.3.jar");
        std::fs::write(&jar, phase_jar("1.21.1")).unwrap();
        install_local_mod(game.path(), &jar).unwrap();
        let mods = game.path().join("mods");
        set_file_state(&mods, "phase-core-0.5.3.jar", false).unwrap();
        remove_incompatible_local_mod(game.path(), "1.21.11").unwrap();
        assert!(mods.join("phase-core-0.5.3.jar.disabled").is_file());

        let next = src.path().join("phase-core-0.6.0.jar");
        std::fs::write(&next, phase_jar("1.21.11")).unwrap();
        install_local_mod(game.path(), &next).unwrap();
        assert!(mods.join("phase-core-0.6.0.jar.disabled").is_file());
        assert_eq!(std::fs::read_dir(&mods).unwrap().count(), 1);
    }

    #[test]
    fn file_state_toggles() {
        let d = TempDir::new("state");
        std::fs::write(d.path().join("a.jar"), b"x").unwrap();
        set_file_state(d.path(), "a.jar", false).unwrap();
        assert!(d.path().join("a.jar.disabled").is_file());
        set_file_state(d.path(), "a.jar", false).unwrap();
        set_file_state(d.path(), "a.jar", true).unwrap();
        assert!(d.path().join("a.jar").is_file() && !d.path().join("a.jar.disabled").exists());
    }

    fn phase_jar(minecraft: &str) -> Vec<u8> {
        fabric_meta::test_jar(&format!(
            r#"{{"id":"phase-core","version":"1.0","depends":{{"minecraft":"{minecraft}"}}}}"#
        ))
    }

    #[test]
    fn local_mod_is_chosen_by_its_minecraft_range() {
        let d = TempDir::new("localmod");
        std::fs::write(d.path().join("phase-core-0.1.0-sources.jar"), phase_jar("*")).unwrap();
        std::fs::write(d.path().join("phase-core-0.1.0-dev.jar"), phase_jar("*")).unwrap();
        assert!(find_local_mod(d.path(), "1.21.1").is_none());
        for (file, range) in [("phase-core-0.5.2.jar", "~1.21.1"), ("phase-core-0.5.2+26.4.jar", ">=26.4 <26.5")] {
            std::fs::write(d.path().join(file), phase_jar(range)).unwrap();
        }
        let pick = |mc| find_local_mod(d.path(), mc).map(|p| p.file_name().unwrap().to_string_lossy().to_string());
        assert_eq!(pick("1.21.1").as_deref(), Some("phase-core-0.5.2.jar"));
        assert_eq!(pick("26.4.1").as_deref(), Some("phase-core-0.5.2+26.4.jar"));
        for none in ["1.21", "1.21.11", "1.16.5", "26.1"] {
            assert_eq!(pick(none), None, "{none}");
        }
        // Файл новее по дате, но старее по версии не выбирается.
        let old = fabric_meta::test_jar(r#"{"id":"phase-core","version":"0.4.9","depends":{"minecraft":"~1.21.1"}}"#);
        std::fs::write(d.path().join("phase-core-0.4.9.jar"), old).unwrap();
        assert_eq!(pick("1.21.1").as_deref(), Some("phase-core-0.5.2.jar"));
        // Ранее поставленный мод не той версии убирается, свой — остаётся.
        let game = TempDir::new("localmod-game");
        install_local_mod(game.path(), &d.path().join("phase-core-0.5.2.jar")).unwrap();
        remove_incompatible_local_mod(game.path(), "1.21.1").unwrap();
        assert!(game.path().join("mods/phase-core-0.5.2.jar").is_file());
        remove_incompatible_local_mod(game.path(), "1.20.1").unwrap();
        assert!(!game.path().join("mods/phase-core-0.5.2.jar").exists());
    }

    #[test]
    fn installs_local_mod_and_replaces_old_version() {
        let src_dir = TempDir::new("src");
        let game = TempDir::new("game");
        let old = src_dir.path().join("phase-core-0.1.0.jar");
        std::fs::write(&old, b"old").unwrap();
        install_local_mod(game.path(), &old).unwrap();
        let new = src_dir.path().join("phase-core-0.2.0.jar");
        std::fs::write(&new, b"new").unwrap();
        install_local_mod(game.path(), &new).unwrap();
        let mods = game.path().join("mods");
        assert!(!mods.join("phase-core-0.1.0.jar").exists());
        assert_eq!(std::fs::read(mods.join("phase-core-0.2.0.jar")).unwrap(), b"new");
        let items = content::list_items(game.path(), ContentKind::Mod);
        assert_eq!(items.len(), 1);
        assert!(items[0].managed);
        assert_eq!(items[0].name, "Phase Core");
        remove_managed(game.path(), LOCAL_MOD_SLUG).unwrap();
        assert!(content::list_items(game.path(), ContentKind::Mod).is_empty());
    }

    #[tokio::test]
    async fn a_pinned_core_mod_stays_while_it_fits_the_game() {
        let d = TempDir::new("corepin");
        let mods = d.path().join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        let jar = fabric_meta::test_jar(r#"{"id":"fabric-api","version":"1","depends":{"minecraft":"1.21.1"}}"#);
        std::fs::write(mods.join("fabric-api-1.jar.disabled"), &jar).unwrap();
        let mut idx = ContentIndex::default();
        let rec = ContentRecord { slug: Some(FABRIC_API_SLUG.into()), core: true, pinned: true, ..Default::default() };
        idx.items.insert("mods/fabric-api-1.jar".into(), rec);
        idx.save(d.path()).unwrap();
        assert_eq!(pinned_file(&idx, &mods, FABRIC_API_SLUG, "1.21.1").as_deref(), Some("fabric-api-1.jar"));
        assert!(pinned_file(&idx, &mods, FABRIC_API_SLUG, "1.21.11").is_none());

        struct Silent;
        impl Reporter for Silent {
            fn report(&self, _: &str, _: u64, _: u64, _: &str) {}
        }
        // Без сети: закреплённый файл только включается.
        let client = net::client().unwrap();
        assert!(sync_fabric_api(&client, d.path(), "1.21.1", &Silent).await.unwrap().is_empty());
        assert_eq!(std::fs::read(mods.join("fabric-api-1.jar")).unwrap(), jar);
        assert!(ContentIndex::load(d.path()) == idx);
    }
}
