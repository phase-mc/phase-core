//! Проверочный прогон без окна Tauri: настоящий путь запуска в новой временной папке до главного
//! меню игры. Только тест с `#[ignore]`, в сборку не попадает. Нужны:
//! `PHASE_PROBE_SOURCE` — папка с уже скачанными assets/libraries/runtime/versions (только копируются),
//! `PHASE_PROBE_MOD` — jar мода Phase Core.
//! `cargo test probe_launch -- --ignored --nocapture`

use crate::launch::{self, LaunchContext};
use crate::paths::Paths;
use crate::progress::Reporter;
use crate::util::{copy_recursive, TempDir};
use crate::{accounts, core, java, jvm, mc, net, presets, profiles::FpsPreset, settings};
use std::io::{BufRead, BufReader};
use std::path::{Path, PathBuf};
use std::sync::mpsc;
use std::time::{Duration, Instant};

const RAM_MB: u32 = 2048;
const LIMIT: Duration = Duration::from_secs(120);
const READY: &str = "Sound engine started";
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
    let (mut ready, mut failed, mut lines) = (false, false, Vec::new());
    while let Ok(line) = rx.recv_timeout(deadline.saturating_duration_since(Instant::now())) {
        if line.contains(READY) && !failed {
            ready = true;
        }
        let bad = FAILED.iter().any(|m| line.contains(m));
        if (bad && !failed) || (ready && deadline > Instant::now() + Duration::from_secs(5)) {
            // Ещё несколько секунд: подробности отказа или падение сразу после звука.
            deadline = deadline.min(Instant::now() + Duration::from_secs(5));
        }
        failed |= bad;
        lines.push(line);
        if Instant::now() >= deadline {
            break;
        }
    }
    let exited = child.try_wait().ok().flatten();
    let _ = child.kill();
    let _ = child.wait();
    println!("время после старта: {} с, сам завершился: {exited:?}", started.elapsed().as_secs());
    (ready && !failed && exited.is_none(), lines)
}

fn env_path(name: &str) -> PathBuf {
    std::env::var_os(name).map(PathBuf::from).unwrap_or_else(|| panic!("задайте {name}"))
}

async fn launch(paths: &Paths, game_dir: &Path, mod_jar: &Path) -> anyhow::Result<(bool, Vec<String>)> {
    let client = net::client()?;
    let java_bin = java::ensure_java(&client, paths, &Silent).await?;
    let prepared = mc::prepare(&client, paths, None, &Silent).await?;
    for w in core::sync(&client, game_dir, &paths.cache_dir(), FpsPreset::Balanced, &Silent).await? {
        println!("предупреждение: {w}");
    }
    core::install_local_mod(game_dir, mod_jar)?;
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

    let mut classpath = prepared.classpath.clone();
    classpath.push(prepared.client_jar.clone());
    let ctx = LaunchContext {
        uuid: accounts::offline_uuid("PhaseProbe"),
        nick: "PhaseProbe".into(),
        jvm_args: jvm::jvm_args(RAM_MB, settings::GcMode::G1, ""),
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
    let (ready, lines) = launch(&paths, &game_dir, &mod_jar).await.unwrap();
    let shown: Vec<&String> = lines.iter().filter(|l| !l.contains("\tat ")).collect();
    for l in shown.iter().rev().take(40).rev() {
        println!("{l}");
    }
    assert!(ready, "игра не дошла до главного меню");
}
