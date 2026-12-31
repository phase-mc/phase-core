//! Проверочный прогон без окна Tauri: настоящий путь запуска в новой временной папке. Только тест
//! с `#[ignore]`, в сборку не попадает. Нужны:
//! `PHASE_PROBE_SOURCE` — папка с уже скачанными assets/libraries/runtime/versions (только копируются),
//! `PHASE_PROBE_MOD` — jar мода Phase Core; не подходит версии — запуск идёт без него.
//! По желанию: `PHASE_PROBE_MC` — версия игры, `PHASE_PROBE_SHOT` и `PHASE_PROBE_OUT` — скрипт
//! PowerShell и путь снимка окна игры, `PHASE_PROBE_LOG` — куда записать весь вывод игры,
//! `PHASE_PROBE_EXTRA` — папка с модами, которые добавить к ядру.
//!
//! Тест проходит, если запустился звуковой движок (конец загрузки ресурсов) и игра после этого
//! ещё 20 секунд жива без ошибок загрузчика. Сам по себе это не доказательство главного меню:
//! у ванили нет строки лога о нём, поэтому экран подтверждает только снимок окна.
//! `cargo test probe_launch -- --ignored --nocapture`

use crate::launch::{self, LaunchContext};
use crate::paths::Paths;
use crate::progress::Reporter;
use crate::util::{copy_recursive, TempDir};
use crate::content::{self, ContentIndex, ContentKind, ContentRecord};
use crate::{accounts, core, fabric_meta, java, jvm, mc, net, presets, profiles::FpsPreset, settings, version_change};
use std::io::{BufRead, BufReader};
use std::path::{Path, PathBuf};
use std::sync::mpsc;
use std::time::{Duration, Instant};

const RAM_MB: u32 = 2048;
const LIMIT: Duration = Duration::from_secs(120);
const LOADED: &str = "Sound engine started";
/// Сколько игра должна прожить после загрузки ресурсов, прежде чем снимать окно.
const SETTLE: Duration = Duration::from_secs(20);
const FAILED: &[&str] = &[
    "Incompatible mods found",
    "Some of your mods are incompatible",
    "ModResolutionException",
    "Could not execute entrypoint",
    "Minecraft has crashed",
    "#@!@# Game crashed",
];

struct Silent;

impl Reporter for Silent {
    fn report(&self, _: &str, _: u64, _: u64, _: &str) {}
}

/// Читает вывод игры, пока не виден исход; свой процесс всегда завершает.
fn watch(mut child: std::process::Child) -> (bool, Vec<String>) {
    let (tx, rx) = mpsc::channel::<String>();
    let streams: [Option<Box<dyn std::io::Read + Send>>; 2] = [
        child.stdout.take().map(|s| Box::new(s) as _),
        child.stderr.take().map(|s| Box::new(s) as _),
    ];
    for stream in streams.into_iter().flatten() {
        let tx = tx.clone();
        std::thread::spawn(move || {
            let mut reader = BufReader::new(stream);
            let mut buf = Vec::new();
            while reader.read_until(b'\n', &mut buf).is_ok_and(|n| n > 0) {
                let _ = tx.send(String::from_utf8_lossy(&buf).trim_end().to_string());
                buf.clear();
            }
        });
    }
    drop(tx);
    let started = Instant::now();
    let mut deadline = started + LIMIT;
    let mut loaded_at = None;
    let (mut failed, mut lines) = (false, Vec::new());
    while Instant::now() < deadline {
        match rx.recv_timeout(Duration::from_millis(500).min(deadline.saturating_duration_since(Instant::now()))) {
            Ok(line) => {
                if line.contains(LOADED) && loaded_at.is_none() {
                    loaded_at = Some(Instant::now());
                    deadline = deadline.min(Instant::now() + SETTLE);
                }
                if !failed && FAILED.iter().any(|m| line.contains(m)) {
                    failed = true;
                    // Ещё несколько секунд: подробности отказа.
                    deadline = deadline.min(Instant::now() + Duration::from_secs(5));
                }
                lines.push(line);
            }
            Err(mpsc::RecvTimeoutError::Timeout) => {}
            Err(mpsc::RecvTimeoutError::Disconnected) => break,
        }
    }
    let exited = child.try_wait().ok().flatten();
    if exited.is_none() {
        snapshot(child.id());
    }
    let _ = child.kill();
    let _ = child.wait();
    println!("время после старта: {} с, сам завершился: {exited:?}", started.elapsed().as_secs());
    if let Some(t) = loaded_at {
        println!("ресурсы загружены через {} с", t.duration_since(started).as_secs());
    }
    (loaded_at.is_some() && !failed && exited.is_none(), lines)
}

/// Снимок только окна своей игры.
fn snapshot(pid: u32) {
    let (Some(script), Some(out)) = (std::env::var_os("PHASE_PROBE_SHOT"), std::env::var_os("PHASE_PROBE_OUT")) else {
        return;
    };
    let r = std::process::Command::new("powershell")
        .args(["-NoProfile", "-ExecutionPolicy", "Bypass", "-File"])
        .arg(script)
        .arg(pid.to_string())
        .arg(out)
        .output();
    match r {
        Ok(o) => println!("снимок: {}", String::from_utf8_lossy(&o.stdout).trim()),
        Err(e) => println!("снимок не сделан: {e}"),
    }
}

fn env_path(name: &str) -> PathBuf {
    std::env::var_os(name).map(PathBuf::from).unwrap_or_else(|| panic!("задайте {name}"))
}

async fn launch(paths: &Paths, game_dir: &Path, mod_jar: &Path, mc_version: &str) -> anyhow::Result<(bool, Vec<String>)> {
    let client = net::client()?;
    let vanilla = mc::load_vanilla(&client, paths, mc_version).await?;
    let (java_bin, java_major) = java::ensure_java(&client, paths, vanilla.java_major(), &Silent).await?;
    println!("Minecraft {mc_version}, Java {java_major}");
    let prepared = mc::prepare(&client, paths, vanilla, None, &Silent).await?;
    println!("Fabric Loader {}", prepared.loader_version);
    for w in core::sync(&client, game_dir, &paths.cache_dir(), mc_version, FpsPreset::Balanced, &Silent).await? {
        println!("предупреждение: {w}");
    }
    for m in core::status(game_dir, FpsPreset::Balanced) {
        println!("ядро {}: {:?} {}", m.slug, m.state, m.version.unwrap_or_default());
    }
    // Свой мод выбирается тем же правилом, что и в лаунчере.
    let candidates = paths.root.join("mod-candidates");
    std::fs::create_dir_all(&candidates)?;
    std::fs::copy(mod_jar, candidates.join(mod_jar.file_name().unwrap()))?;
    match core::find_local_mod(&candidates, mc_version) {
        Some(jar) => core::install_local_mod(game_dir, &jar)?,
        None => println!("мод Phase Core не подходит версии {mc_version}"),
    }
    if let Some(extra) = std::env::var_os("PHASE_PROBE_EXTRA") {
        let index = ContentIndex::load(game_dir);
        for e in std::fs::read_dir(extra)?.flatten() {
            let to = game_dir.join("mods").join(e.file_name());
            // Моды ядра уже стоят в своей версии.
            let id = |p: &Path| fabric_meta::read_jar(p).map(|m| m.id);
            let ours = index.items.keys().any(|k| id(&game_dir.join(k)).is_some_and(|i| Some(i) == id(&e.path())));
            if !ours {
                std::fs::copy(e.path(), to)?;
            }
        }
    }
    presets::apply_preset(game_dir, FpsPreset::Balanced)?;
    presets::apply_launch_options(game_dir, settings::Language::Ru, false)?;
    // Без звука и без экрана первого запуска: нужен только признак главного меню.
    let options = std::fs::read_to_string(presets::options_path(game_dir))?;
    let options = presets::merge_options(&options, &[("soundCategory_master", "0.0"), ("onboardAccessibility", "false")]);
    std::fs::write(presets::options_path(game_dir), options)?;
    let mut mods: Vec<String> = std::fs::read_dir(game_dir.join("mods"))?
        .flatten()
        .map(|e| e.file_name().to_string_lossy().to_string())
        .collect();
    mods.sort();
    println!("mods: {}", mods.join(", "));
    // Что скажет наша проверка о тех же файлах: сверяем с ответом самого Fabric в логе.
    let env = crate::modcheck::Env { mc: mc_version.into(), loader: Some(prepared.loader_version.clone()), java: Some(java_major) };
    for p in crate::modcheck::check(game_dir, &env) {
        println!("проверка модов: {:?} {} -> {} {:?}, стоит {:?}", p.kind, p.name, p.need, p.wants, p.found);
    }

    let mut classpath = prepared.classpath.clone();
    classpath.push(prepared.client_jar.clone());
    let mut jvm_args = jvm::jvm_args(java_major, RAM_MB, settings::GcMode::G1, "");
    jvm_args.push(prepared.logging_arg.clone());
    jvm_args.push("-Dlog4j2.formatMsgNoLookups=true".into());
    jvm_args.extend(launch::offline_api_args(mc_version));
    let ctx = LaunchContext {
        uuid: accounts::offline_uuid("PhaseProbe"),
        nick: "PhaseProbe".into(),
        access_token: None,
        jvm_args,
        resolution: Some((854, 480)),
        game_dir: game_dir.to_path_buf(),
        assets_root: paths.assets_dir(),
        assets_index_name: prepared.assets_index.clone(),
        natives_dir: prepared.natives_dir.clone(),
        libraries_dir: paths.libraries_dir(),
        classpath,
        quick_play: Vec::new(),
    };
    let args = launch::build_args(&prepared.version, &ctx, &mc::OsInfo::current());
    Ok(watch(launch::spawn(&java_bin, &args, game_dir)?))
}

/// Профиль версии `from` с модами Modrinth, своим jar и выключенным модом ядра → смена на `to`.
async fn change_version(paths: &Paths, game_dir: &Path, mod_jar: &Path, from: &str, to: &str) -> anyhow::Result<()> {
    let client = net::client()?;
    core::sync(&client, game_dir, &paths.cache_dir(), from, FpsPreset::Balanced, &Silent).await?;
    core::install_local_mod(game_dir, mod_jar)?;
    let mods = ContentKind::Mod.dir(game_dir);
    let mut index = ContentIndex::load(game_dir);
    for slug in ["modmenu", "placeholder-api", "appleskin", "jade", "mouse-tweaks"] {
        let list = content::fetch_versions(&client, slug, ContentKind::Mod, from).await?;
        let (v, f) = content::pick_version(&list, ContentKind::Mod, from).ok_or_else(|| anyhow::anyhow!("{slug}: нет версии"))?;
        content::download_file(&client, &mods, f, &|_, _| {}).await?;
        index.items.insert(
            content::index_key(ContentKind::Mod, &f.filename),
            ContentRecord { project_id: Some(v.project_id.clone()), ..Default::default() },
        );
    }
    let own = r#"{"id":"probe-own","version":"1","depends":{"minecraft":"~1.21.1 <1.21.2"}}"#;
    std::fs::write(mods.join("probe-own.jar"), fabric_meta::test_jar(own))?;
    let (lithium, _) = index.find(ContentKind::Mod, Some("lithium"), None).ok_or_else(|| anyhow::anyhow!("нет lithium"))?;
    core::set_file_state(&mods, &lithium, false)?;
    index.save(game_dir)?;

    let ready = version_change::prepare(&client, game_dir, to, &|n, total| println!("скачано {n}/{total}")).await?;
    let ((), updated, disabled) = version_change::apply(game_dir, ready, || Ok(()))?;
    println!("смена {from} → {to}: обновлено {updated}, выключено {disabled:?}");
    Ok(())
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "скачивает файлы и запускает настоящую игру"]
async fn probe_launch() {
    let source = env_path("PHASE_PROBE_SOURCE");
    let mod_jar = env_path("PHASE_PROBE_MOD");
    let temp = TempDir::new("probe");
    let paths = Paths::new(temp.path().to_path_buf());
    for part in ["assets", "libraries", "runtime", "versions"] {
        if source.join(part).is_dir() {
            copy_recursive(&source.join(part), &temp.path().join(part)).unwrap();
        }
    }
    let game_dir = paths.game_dir("default").unwrap();
    std::fs::create_dir_all(&game_dir).unwrap();
    let mc_version = std::env::var("PHASE_PROBE_MC").unwrap_or_else(|_| mc::DEFAULT_MC_VERSION.into());
    // PHASE_PROBE_CHANGE — версия, на которую перевести профиль с модами перед запуском.
    let mc_version = match std::env::var("PHASE_PROBE_CHANGE") {
        Ok(to) => {
            change_version(&paths, &game_dir, &mod_jar, &mc_version, &to).await.unwrap();
            to
        }
        Err(_) => mc_version,
    };
    let (ready, lines) = launch(&paths, &game_dir, &mod_jar, &mc_version).await.unwrap();
    if let Some(log) = std::env::var_os("PHASE_PROBE_LOG") {
        std::fs::write(log, lines.join("\n")).unwrap();
    }
    let shown: Vec<&String> = lines.iter().filter(|l| !l.contains("\tat ")).collect();
    for l in shown.iter().rev().take(40).rev() {
        println!("{l}");
    }
    assert!(ready, "игра не загрузилась или упала");
}

/// Проверка модов на настоящих папках, только чтение: `PHASE_PROBE_DIRS` — `версия игры=папка игры`
/// через `;`. Печатает всё, что нашлось бы перед запуском.
#[test]
#[ignore = "нужны папки с настоящими модами"]
fn probe_modcheck() {
    let dirs = std::env::var("PHASE_PROBE_DIRS").expect("PHASE_PROBE_DIRS");
    for (mc, dir) in dirs.split(';').filter_map(|d| d.split_once('=')) {
        let started = Instant::now();
        let env = crate::modcheck::Env { mc: mc.to_string(), loader: Some("0.99.0".into()), java: Some(99) };
        let list = crate::modcheck::check(Path::new(dir), &env);
        println!("== {mc} {dir}: {} за {} мс", list.len(), started.elapsed().as_millis());
        for p in list {
            println!("{:?} {} ({}) -> {} {:?}, стоит {:?}", p.kind, p.name, p.file, p.need, p.wants, p.found);
        }
    }
}
