//! Запуск игры: конвейер подготовки, процесс, логи, состояние, время игры.

use crate::accounts;
use crate::backups;
use crate::core;
use crate::configs;
use crate::error::{ApiError, ApiResult, ErrorCode, WithCode};
use crate::friends;
use crate::java;
use crate::jvm;
use crate::lan;
use crate::launch::{self, LaunchContext, QuickPlay};
use crate::mc::{self, OsInfo};
use crate::modcheck;
use crate::msauth;
use crate::presets::{self, LauncherSync};
use crate::profiles::{self, Profile};
use crate::progress::{Reporter, TauriReporter};
use crate::settings::{Accent, Account, AccountKind, GcMode, Language, Settings};
use crate::skins;
use crate::sounds;
use crate::state::{lock, AppState};
use crate::util::now_ms;
use crate::versions;
use crate::worlds;
use anyhow::Result;
use serde::Serialize;
use std::collections::VecDeque;
use std::io::{BufRead, BufReader, Write};
use std::path::PathBuf;
use std::process::Child;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;
use tauri::{AppHandle, Emitter, Manager};

pub const LOG_CAPACITY: usize = 2000;
const LOG_FLUSH: Duration = Duration::from_millis(150);
const MAX_LINE_CHARS: usize = 4000;

pub const STATE_EVENT: &str = "game://state";
pub const LOG_EVENT: &str = "game://log";
pub const EXIT_EVENT: &str = "game://exit";
pub const SETTINGS_EVENT: &str = "settings://changed";
pub const WARDROBE_EVENT: &str = "wardrobe://changed";
pub const FRIENDS_EVENT: &str = "friends://changed";

#[derive(Serialize, Clone, Copy, Debug, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum GamePhase {
    Idle,
    Preparing,
    Running,
}

#[derive(Serialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct GameState {
    pub phase: GamePhase,
    pub profile_id: Option<String>,
    pub pid: Option<u32>,
    pub started_at: Option<i64>,
    pub last_exit_code: Option<i32>,
    /// Прошлый запуск завершился падением (ненулевой код без остановки пользователем).
    pub last_crashed: bool,
    /// Профиль прошлого запуска.
    pub last_profile_id: Option<String>,
}

impl GameState {
    pub fn idle(last_exit_code: Option<i32>) -> Self {
        Self {
            phase: GamePhase::Idle,
            profile_id: None,
            pid: None,
            started_at: None,
            last_exit_code,
            last_crashed: false,
            last_profile_id: None,
        }
    }

    /// Простой после ошибки подготовки: сведения о прошлом запуске не теряются.
    fn idle_after(prev: &GameState) -> Self {
        Self {
            last_crashed: prev.last_crashed,
            last_profile_id: prev.last_profile_id.clone(),
            ..Self::idle(prev.last_exit_code)
        }
    }
}

#[derive(Serialize, Clone, Debug, PartialEq)]
pub struct LogEntry {
    pub line: String,
    pub stream: &'static str,
    pub ts: i64,
}

#[derive(Serialize, Clone, Debug)]
pub struct LogBatch {
    pub entries: Vec<LogEntry>,
}

/// Ответ `game_play`: применён ли прямой вход. `false` при заданной цели — версия игры его не
/// умеет, открылось главное меню.
#[derive(Serialize, Clone, Copy, Debug, Default, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct PlayResult {
    pub quick_play: bool,
}

#[derive(Serialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct GameExit {
    pub profile_id: String,
    pub code: Option<i32>,
    pub crashed: bool,
}

/// Кольцевой буфер последних строк лога.
pub struct LogRing {
    cap: usize,
    buf: VecDeque<LogEntry>,
}

impl LogRing {
    pub fn new(cap: usize) -> Self {
        Self {
            cap,
            buf: VecDeque::with_capacity(cap.min(256)),
        }
    }
    pub fn push(&mut self, e: LogEntry) {
        if self.buf.len() == self.cap {
            self.buf.pop_front();
        }
        self.buf.push_back(e);
    }
    pub fn lines(&self) -> Vec<String> {
        self.buf.iter().map(|e| e.line.clone()).collect()
    }
    pub fn clear(&mut self) {
        self.buf.clear();
    }
    #[cfg(test)]
    pub fn len(&self) -> usize {
        self.buf.len()
    }
}

pub struct GameRuntime {
    pub state: GameState,
    pub logs: LogRing,
    child: Option<Arc<Mutex<Child>>>,
    stop_requested: bool,
    cancel: bool,
}

impl GameRuntime {
    pub fn new() -> Self {
        Self {
            state: GameState::idle(None),
            logs: LogRing::new(LOG_CAPACITY),
            child: None,
            stop_requested: false,
            cancel: false,
        }
    }
}

impl Default for GameRuntime {
    fn default() -> Self {
        Self::new()
    }
}

fn emit_state(app: &AppHandle, state: &GameState) {
    let _ = app.emit(STATE_EVENT, state.clone());
}

fn set_state(app: &AppHandle, state: &AppState, next: GameState) {
    lock(&state.game).state = next.clone();
    emit_state(app, &next);
}

fn log_line(app: &AppHandle, state: &AppState, line: &str) {
    let entry = LogEntry {
        line: format!("[Phase Core] {line}"),
        stream: "out",
        ts: now_ms(),
    };
    lock(&state.game).logs.push(entry.clone());
    let _ = app.emit(LOG_EVENT, LogBatch { entries: vec![entry] });
}

#[derive(Debug)]
struct Cancelled;

impl std::fmt::Display for Cancelled {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("Запуск отменён")
    }
}

impl std::error::Error for Cancelled {}

fn check_cancel(state: &AppState) -> Result<()> {
    if lock(&state.game).cancel {
        return Err(Cancelled.into());
    }
    Ok(())
}

/// Команда `game_play`: возвращается после старта процесса игры.
/// `anyway` — запустить, даже если Fabric, по нашей проверке, остановится на модах.
pub async fn play(app: AppHandle, profile_id: String, quick: Option<QuickPlay>, anyway: bool) -> ApiResult<PlayResult> {
    let state = app.state::<AppState>();
    let profile = state.profiles_snapshot().get(&profile_id)?.clone();
    let settings = state.settings_snapshot();
    if accounts::active(&settings).is_none() {
        return Err(ApiError::new(ErrorCode::InvalidNick, "Добавь аккаунт, чтобы играть"));
    }
    crate::net::forget_failures();
    let quick_args = match &quick {
        Some(q) => {
            let dir = state
                .paths
                .game_dir(&profile.id)
                .ok_or_else(|| ApiError::invalid_input("Некорректный id профиля"))?;
            launch::quick_play_args(q, &dir)?
        }
        None => Vec::new(),
    };
    // Цель проверена всегда, но до 1.20 у игры нет таких аргументов.
    let supported = versions::has_quick_play(&profile.mc_version);
    let asked_quick = quick.is_some();
    let (quick, quick_args) = match supported {
        true => (quick, quick_args),
        false => (None, Vec::new()),
    };
    let result = PlayResult { quick_play: quick.is_some() };
    {
        // Замок копий держим до смены фазы: после неё копирование само увидит запущенную игру.
        let _op = backups::begin()?;
        let mut g = lock(&state.game);
        if g.state.phase != GamePhase::Idle {
            return Err(ApiError::busy("Игра уже запускается или запущена"));
        }
        // Моды от оборванной смены версии не должны попасть в игру прежней.
        if let Some(dir) = state.paths.game_dir(&profile.id) {
            crate::version_change::recover(&dir, &profile.mc_version);
        }
        g.cancel = false;
        g.stop_requested = false;
        g.logs.clear();
        g.state = GameState {
            phase: GamePhase::Preparing,
            profile_id: Some(profile.id.clone()),
            pid: None,
            started_at: None,
            last_exit_code: g.state.last_exit_code,
            last_crashed: g.state.last_crashed,
            last_profile_id: g.state.last_profile_id.clone(),
        };
        emit_state(&app, &g.state);
    }
    match run_pipeline(&app, &state, &profile, &settings, quick_args, quick.as_ref(), asked_quick, anyway).await {
        Ok(()) => Ok(result),
        Err(e) => {
            let prev = lock(&state.game).state.clone();
            set_state(&app, &state, GameState::idle_after(&prev));
            if e.downcast_ref::<Cancelled>().is_some() {
                Ok(PlayResult::default())
            } else {
                Err(e.into())
            }
        }
    }
}

/// Команда `game_stop`: прерывает подготовку или завершает процесс.
pub fn stop(app: &AppHandle) -> ApiResult<()> {
    let state = app.state::<AppState>();
    let mut g = lock(&state.game);
    match g.state.phase {
        GamePhase::Idle => {}
        GamePhase::Preparing => g.cancel = true,
        GamePhase::Running => {
            g.stop_requested = true;
            if let Some(child) = &g.child {
                let _ = lock(child).kill();
            }
        }
    }
    Ok(())
}

/// Токен для лицензионного аккаунта. Без сети или с устаревшим входом игра всё равно
/// запускается: одиночные миры доступны, об ограничении говорит предупреждение.
async fn licensed_account(
    state: &AppState,
    app: &AppHandle,
    account: Account,
    warnings: &mut Vec<String>,
) -> (Account, Option<String>) {
    if account.kind != AccountKind::Microsoft {
        return (account, None);
    }
    match msauth::session(&state.client, &account.uuid, now_ms()).await {
        Ok(s) => {
            let mut account = account;
            if account.nick != s.nick {
                let saved = state.update_settings(|x| {
                    crate::accounts::rename_microsoft(x, &s.uuid, &s.nick);
                    Ok(())
                });
                if let Ok(((), all)) = saved {
                    let _ = app.emit(SETTINGS_EVENT, all);
                }
                account.nick = s.nick;
            }
            (account, Some(s.access_token))
        }
        Err(e) => {
            warnings.push(format!("{e}. Серверы с проверкой лицензии сейчас не пустят"));
            (account, None)
        }
    }
}

#[allow(clippy::too_many_arguments)]
async fn run_pipeline(
    app: &AppHandle,
    state: &AppState,
    profile: &Profile,
    settings: &Settings,
    quick_args: Vec<String>,
    quick: Option<&QuickPlay>,
    asked_quick: bool,
    anyway: bool,
) -> Result<()> {
    let paths = &state.paths;
    let client = &state.client;
    let game_dir = paths
        .game_dir(&profile.id)
        .ok_or_else(|| ApiError::invalid_input("Некорректный id профиля"))?;
    std::fs::create_dir_all(&game_dir)?;
    let rep = TauriReporter {
        app: app.clone(),
        profile_id: profile.id.clone(),
    };
    let mut warnings: Vec<String> = Vec::new();
    let account = accounts::active(settings)
        .cloned()
        .ok_or_else(|| ApiError::new(ErrorCode::InvalidNick, "Добавь аккаунт, чтобы играть"))?;

    // Профиль версии нужен раньше Java: он называет её основную версию.
    let mc_version = profile.mc_version.as_str();
    let vanilla = mc::load_vanilla(client, paths, mc_version).await.default_code(ErrorCode::Launch)?;

    // java
    let (java_bin, java_major) = java::ensure_java(client, paths, vanilla.java_major(), &rep)
        .await
        .default_code(ErrorCode::Java)?;
    check_cancel(state)?;

    // version, libraries, assets, fabric
    let prepared = mc::prepare(client, paths, vanilla, profile.pinned_loader(), &rep).await.default_code(ErrorCode::Launch)?;
    let _ = state.update_profiles(|p| {
        p.set_loader_version(&profile.id, &prepared.loader_version);
        Ok(())
    });
    check_cancel(state)?;

    // mods
    rep.report("mods", 0, 1, "");
    if profile.core {
        warnings.extend(core::sync(client, &game_dir, &paths.cache_dir(), mc_version, profile.fps_preset, &rep).await?);
    } else {
        core::disable_core(&game_dir)?;
        warnings.extend(core::sync_fabric_api(client, &game_dir, mc_version, &rep).await?);
    }
    match core::sync_local_mod(&game_dir, mc_version) {
        Ok(true) => {}
        Ok(false) => warnings.push(format!("Нет мода Phase Core для Minecraft {mc_version} — игра запустится без него")),
        Err(e) => warnings.push(format!("Мод Phase Core не подключён: {e:#}")),
    }
    if profile.companion {
        let lookup = lan::companion_lookup(client, &state.lan_cache, mc_version).await;
        if let Some(w) = lan::sync_companion(client, &game_dir, true, &lookup).await? {
            warnings.push(w);
        }
    } else {
        let _ = core::remove_managed(&game_dir, core::COMPANION_SLUG);
    }
    if !anyway {
        let env = modcheck::Env {
            mc: mc_version.to_string(),
            loader: Some(prepared.loader_version.clone()),
            java: Some(java_major),
        };
        modcheck::remember(&profile.id, &env);
        let dir = game_dir.clone();
        let problems = tokio::task::spawn_blocking(move || modcheck::check(&dir, &env)).await.unwrap_or_default();
        if !problems.is_empty() {
            return Err(modcheck::refuse(&problems).into());
        }
    }
    rep.report("mods", 1, 1, "");
    check_cancel(state)?;

    // configs
    rep.report("configs", 0, 1, "");
    if profile.core {
        presets::apply_preset(&game_dir, profile.fps_preset)?;
    }
    presets::apply_launch_options(&game_dir, settings.language, settings.window.fullscreen)?;
    presets::write_sync(
        &game_dir,
        &LauncherSync::new(settings.language, &profile.id, &profile.name, profile.fps_preset)
            .with_look(settings.theme, settings.accent),
    )?;
    // Папки конфигов и своих звуков, копия списка друзей.
    if let Err(e) = configs::ensure_dir(&game_dir).and_then(|_| sounds::ensure_dirs(&game_dir)) {
        warnings.push(format!("Папки конфигов и звуков не созданы: {e}"));
    }
    let adopted = {
        let _g = lock(&state.friends);
        friends::sync_for_launch(paths, &game_dir)
    };
    match adopted {
        Ok(Some(list)) => {
            let _ = app.emit(FRIENDS_EVENT, list);
        }
        Ok(None) => {}
        Err(e) => warnings.push(format!("Список друзей не передан в игру: {e}")),
    }
    rep.report("configs", 1, 1, "");

    // skin
    rep.report("skin", 0, 1, "");
    match skins::refresh_for_launch(client, paths).await {
        Ok(Some(w)) => warnings.push(w),
        Ok(None) => {}
        Err(e) => warnings.push(format!("Скин не подготовлен: {e:#}")),
    }
    if let Err(e) = skins::sync_skin_json(paths, &game_dir) {
        warnings.push(format!("skin.json не записан: {e:#}"));
    }
    rep.report("skin", 1, 1, "");
    check_cancel(state)?;

    // launch
    rep.report("launch", 0, 1, "");
    let (account, access_token) = licensed_account(state, app, account, &mut warnings).await;
    let mut classpath = prepared.classpath.clone();
    classpath.push(prepared.client_jar.clone());
    let ram = profiles::effective_ram(profile, settings.ram_mb, state.max_ram_mb);
    let mut jvm_args = jvm::jvm_args(java_major, ram, settings.gc, &settings.extra_jvm_args);
    // Защита от Log4Shell: после пользовательских аргументов, чтобы её не перекрыли.
    jvm_args.push(prepared.logging_arg.clone());
    jvm_args.push("-Dlog4j2.formatMsgNoLookups=true".into());
    if access_token.is_none() {
        jvm_args.extend(launch::offline_api_args(mc_version));
    }
    if settings.gc == GcMode::Zgc && !jvm::supports_zgc(java_major) {
        warnings.push(format!("ZGC нет в Java {java_major} — запускаем с G1"));
    }
    if quick.is_none() && asked_quick {
        warnings.push(format!("Прямой вход появился в Minecraft 1.20 — {mc_version} откроется в меню"));
    }
    let secret = access_token.clone();
    let ctx = LaunchContext {
        uuid: account.uuid.clone(),
        nick: account.nick.clone(),
        access_token,
        jvm_args,
        resolution: Some((settings.window.width, settings.window.height)),
        game_dir: game_dir.clone(),
        assets_root: paths.assets_dir(),
        assets_index_name: prepared.assets_index.clone(),
        natives_dir: prepared.natives_dir.clone(),
        libraries_dir: paths.libraries_dir(),
        classpath,
        quick_play: quick_args,
    };
    let args = launch::build_args(&prepared.version, &ctx, &OsInfo::current());
    let mut child = launch::spawn(&java_bin, &args, &game_dir).code(ErrorCode::Launch)?;
    let started_at = now_ms();
    let pid = child.id();
    let stdout = child.stdout.take();
    let stderr = child.stderr.take();
    let child = Arc::new(Mutex::new(child));
    {
        let mut g = lock(&state.game);
        g.child = Some(child.clone());
        g.state = GameState {
            phase: GamePhase::Running,
            profile_id: Some(profile.id.clone()),
            pid: Some(pid),
            started_at: Some(started_at),
            last_exit_code: g.state.last_exit_code,
            last_crashed: g.state.last_crashed,
            last_profile_id: g.state.last_profile_id.clone(),
        };
        emit_state(app, &g.state);
    }
    lock(&state.playtime).begin(paths, &profile.id, started_at);
    if let Some(q) = quick {
        if q.kind == launch::QuickKind::Server {
            worlds::record_join(&game_dir, &q.target, started_at);
        }
    }
    for w in &warnings {
        log_line(app, state, w);
    }
    rep.report("launch", 1, 1, "");

    if settings.minimize_on_launch {
        if let Some(w) = app.get_webview_window("main") {
            let _ = w.minimize();
        }
    }

    let monitor = Monitor {
        app: app.clone(),
        profile_id: profile.id.clone(),
        game_dir,
        started_at,
        child,
        minimized: settings.minimize_on_launch,
        written: (settings.language, settings.accent),
        secret,
    };
    std::thread::Builder::new()
        .name("game-monitor".into())
        .spawn(move || monitor.run(stdout, stderr))
        .map_err(|e| ApiError::new(ErrorCode::Launch, format!("Не удалось следить за игрой: {e}")))?;
    Ok(())
}

struct Monitor {
    app: AppHandle,
    profile_id: String,
    game_dir: PathBuf,
    started_at: i64,
    child: Arc<Mutex<Child>>,
    minimized: bool,
    /// Язык и акцент, записанные в `launcher-sync.json` перед запуском.
    written: (Language, Accent),
    /// Токен игры: старые версии и отчёты Java могут напечатать его в журнал.
    secret: Option<String>,
}

/// Убирает токен из строки журнала.
fn redact(line: &str, secret: Option<&str>) -> String {
    match secret {
        Some(s) if !s.is_empty() => line.replace(s, "•••"),
        _ => line.to_string(),
    }
}

fn read_stream(
    app: AppHandle,
    stream: &'static str,
    source: impl std::io::Read + Send + 'static,
    pending: Arc<Mutex<Vec<LogEntry>>>,
    file: Arc<Mutex<Option<std::fs::File>>>,
    secret: Option<String>,
) -> std::thread::JoinHandle<()> {
    std::thread::spawn(move || {
        let mut reader = BufReader::new(source);
        let mut buf = Vec::new();
        loop {
            buf.clear();
            match reader.read_until(b'\n', &mut buf) {
                Ok(0) | Err(_) => break,
                Ok(_) => {}
            }
            let text = String::from_utf8_lossy(&buf);
            let text = redact(&text, secret.as_deref());
            let line: String = text.trim_end_matches(['\r', '\n']).chars().take(MAX_LINE_CHARS).collect();
            if let Some(f) = lock(&file).as_mut() {
                let _ = writeln!(f, "{line}");
            }
            let entry = LogEntry {
                line,
                stream,
                ts: now_ms(),
            };
            let state = app.state::<AppState>();
            lock(&state.game).logs.push(entry.clone());
            lock(&pending).push(entry);
        }
    })
}

impl Monitor {
    fn run(self, stdout: Option<std::process::ChildStdout>, stderr: Option<std::process::ChildStderr>) {
        let log_path = self.game_dir.join("logs").join("launcher-game.log");
        let file = std::fs::create_dir_all(log_path.parent().expect("logs dir"))
            .and_then(|_| std::fs::File::create(&log_path))
            .ok();
        let file = Arc::new(Mutex::new(file));
        let pending: Arc<Mutex<Vec<LogEntry>>> = Arc::new(Mutex::new(Vec::new()));
        let done = Arc::new(AtomicBool::new(false));

        let mut readers = Vec::new();
        if let Some(s) = stdout {
            readers.push(read_stream(self.app.clone(), "out", s, pending.clone(), file.clone(), self.secret.clone()));
        }
        if let Some(s) = stderr {
            readers.push(read_stream(self.app.clone(), "err", s, pending.clone(), file.clone(), self.secret.clone()));
        }

        let flusher = {
            let app = self.app.clone();
            let pending = pending.clone();
            let done = done.clone();
            std::thread::spawn(move || loop {
                std::thread::sleep(LOG_FLUSH);
                let finished = done.load(Ordering::SeqCst);
                let batch: Vec<LogEntry> = std::mem::take(&mut *lock(&pending));
                if !batch.is_empty() {
                    let _ = app.emit(LOG_EVENT, LogBatch { entries: batch });
                }
                if finished {
                    break;
                }
            })
        };

        let status = loop {
            let r = lock(&self.child).try_wait();
            match r {
                Ok(Some(s)) => break Some(s),
                Ok(None) => {
                    self.count(false);
                    std::thread::sleep(Duration::from_millis(200));
                }
                Err(_) => break None,
            }
        };

        self.count(true);

        // Дочитываем хвост логов, но не ждём бесконечно.
        let deadline = std::time::Instant::now() + Duration::from_secs(2);
        while readers.iter().any(|h| !h.is_finished()) && std::time::Instant::now() < deadline {
            std::thread::sleep(Duration::from_millis(20));
        }
        done.store(true, Ordering::SeqCst);
        let _ = flusher.join();

        self.finish(status.and_then(|s| s.code()));
    }

    /// Время в игре: пока она идёт и когда закрылась.
    fn count(&self, closed: bool) {
        let state = self.app.state::<AppState>();
        let done = {
            let mut h = lock(&state.playtime);
            if closed {
                h.finish(&state.paths, now_ms())
            } else {
                h.tick(&state.paths, now_ms())
            }
        };
        if done.is_none() && !closed {
            return;
        }
        // Игра, закрытая сразу, времени не добавит, но последний запуск всё равно был.
        let secs = done.map_or(0, |s| s.secs());
        let _ = state.update_profiles(|p| {
            p.record_session(&self.profile_id, self.started_at, secs);
            Ok(())
        });
    }

    fn finish(&self, code: Option<i32>) {
        let state = self.app.state::<AppState>();
        let stop_requested = {
            let mut g = lock(&state.game);
            g.child = None;
            g.stop_requested
        };
        let crashed = code != Some(0) && !stop_requested;
        if !crashed {
            worlds::record_ok(&self.game_dir, now_ms());
        }

        // Язык и акцент, которые игрок мог сменить в игре.
        let back = presets::read_back(&self.game_dir);
        if let Ok(((), next)) = state.update_settings(|s| {
            if presets::adopt_sync(s, back, self.written) {
                Ok(())
            } else {
                Err(ApiError::new(ErrorCode::Unknown, "без изменений"))
            }
        }) {
            let _ = self.app.emit(SETTINGS_EVENT, next);
        }

        // Друзья, которых игрок мог добавить или убрать в игре.
        let adopted = {
            let _g = lock(&state.friends);
            friends::adopt_game_copy(&state.paths, &self.game_dir)
        };
        match adopted {
            Ok(Some(list)) => {
                let _ = self.app.emit(FRIENDS_EVENT, list);
            }
            Ok(None) => {}
            Err(e) => log_line(&self.app, &state, &format!("Список друзей из игры не перенесён: {e}")),
        }

        // Скин и плащ, которые игрок мог сменить в игровом гардеробе.
        let wardrobe = {
            let _g = lock(&state.libraries);
            skins::adopt_game_choice(&state.paths, &self.game_dir)
        };
        match wardrobe {
            Ok(Some(change)) => {
                let _ = self.app.emit(WARDROBE_EVENT, change);
            }
            Ok(None) => {}
            Err(e) => log_line(&self.app, &state, &format!("Гардероб из игры не перенесён: {e:#}")),
        }

        set_state(
            &self.app,
            &state,
            GameState {
                last_crashed: crashed,
                last_profile_id: Some(self.profile_id.clone()),
                ..GameState::idle(code)
            },
        );
        let _ = self.app.emit(
            EXIT_EVENT,
            GameExit {
                profile_id: self.profile_id.clone(),
                code,
                crashed,
            },
        );
        if self.minimized {
            if let Some(w) = self.app.get_webview_window("main") {
                let _ = w.unminimize();
                let _ = w.set_focus();
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn entry(n: usize) -> LogEntry {
        LogEntry {
            line: format!("line {n}"),
            stream: "out",
            ts: n as i64,
        }
    }

    #[test]
    fn the_game_token_never_reaches_the_log() {
        assert_eq!(redact("Session ID is token:abc.def:1", Some("abc.def")), "Session ID is token:•••:1");
        assert_eq!(redact("line", None), "line");
        assert_eq!(redact("line", Some("")), "line");
    }

    #[test]
    fn ring_keeps_last_2000_lines() {
        let mut ring = LogRing::new(LOG_CAPACITY);
        for i in 0..2500 {
            ring.push(entry(i));
        }
        assert_eq!(ring.len(), 2000);
        let lines = ring.lines();
        assert_eq!(lines.first().unwrap(), "line 500");
        assert_eq!(lines.last().unwrap(), "line 2499");
        ring.clear();
        assert_eq!(ring.len(), 0);
        assert!(ring.lines().is_empty());
    }

    #[test]
    fn ring_below_capacity_keeps_order() {
        let mut ring = LogRing::new(3);
        ring.push(entry(1));
        ring.push(entry(2));
        assert_eq!(ring.lines(), ["line 1", "line 2"]);
        ring.push(entry(3));
        ring.push(entry(4));
        assert_eq!(ring.lines(), ["line 2", "line 3", "line 4"]);
    }

    #[test]
    fn event_payload_shapes() {
        let s = serde_json::to_value(GameState::idle(Some(1))).unwrap();
        assert_eq!(s["phase"], "idle");
        assert!(s["profileId"].is_null());
        assert_eq!(s["lastExitCode"], 1);
        let b = serde_json::to_value(LogBatch { entries: vec![entry(1)] }).unwrap();
        assert_eq!(b["entries"][0]["line"], "line 1");
        assert_eq!(b["entries"][0]["stream"], "out");
        assert_eq!(b["entries"][0]["ts"], 1);
        let e = serde_json::to_value(GameExit { profile_id: "default".into(), code: None, crashed: true }).unwrap();
        assert_eq!(e["profileId"], "default");
        assert!(e["code"].is_null());
        assert_eq!(e["crashed"], true);
        let p = serde_json::to_value(GamePhase::Preparing).unwrap();
        assert_eq!(p, "preparing");
    }
}
