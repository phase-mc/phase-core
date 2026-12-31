//! Время в игре: `<appData>/playtime.json` хранит отрезки «начал — закончил», по дням их раскладывает
//! интерфейс (он знает часовой пояс). Идущая игра отмечается в `playtime-live.json`: если лаунчер закрыли
//! раньше игры, отрезок восстановится при следующем запуске. Никуда не отправляется.

use crate::net;
use crate::paths::{is_safe_id, Paths};
use crate::screenshots::mtime_ms;
use anyhow::Result;
use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};

const SCHEMA: u32 = 1;
/// Больше пяти лет при десяти играх в день; дальше уходят самые старые.
const MAX_SPANS: usize = 20_000;
const MAX_FILE_BYTES: u64 = 8 * 1024 * 1024;
/// Лаунчер проверяет игру пять раз в секунду; пауза длиннее — компьютер спал или перевели часы.
const MAX_GAP_MS: i64 = 60_000;
/// Как часто отметка идущей игры пишется на диск.
const SAVE_EVERY_MS: i64 = 60_000;
/// Короче секунды — игра не открылась, считать нечего.
const MIN_SPAN_MS: i64 = 1000;

/// Отрезок игры, время в мс от эпохи. Пустой `profile_id` — профиль удалён.
#[derive(Serialize, Deserialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Span {
    pub profile_id: String,
    pub start: i64,
    pub end: i64,
}

impl Span {
    pub fn secs(&self) -> u64 {
        ((self.end - self.start).max(0) / 1000) as u64
    }
}

#[derive(Serialize, Deserialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
struct Stored {
    schema: u32,
    since: i64,
    spans: Vec<Span>,
}

/// Ответ интерфейсу: с какого времени ведётся учёт и все отрезки, идущая игра — последней.
#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Playtime {
    pub since: i64,
    pub spans: Vec<Span>,
    /// Последний отрезок ещё идёт: в сумме профиля его пока нет.
    pub live: bool,
}

#[derive(Debug)]
struct Live {
    span: Span,
    saved_at: i64,
}

#[derive(Debug)]
pub struct History {
    since: i64,
    spans: Vec<Span>,
    live: Option<Live>,
}

fn file(paths: &Paths) -> PathBuf {
    paths.root.join("playtime.json")
}

fn live_file(paths: &Paths) -> PathBuf {
    paths.root.join("playtime-live.json")
}

fn read_small(path: &Path) -> Option<String> {
    let meta = std::fs::metadata(path).ok()?;
    if !meta.is_file() || meta.len() > MAX_FILE_BYTES {
        return None;
    }
    std::fs::read_to_string(path).ok()
}

fn valid(s: &Span) -> bool {
    (s.profile_id.is_empty() || is_safe_id(&s.profile_id)) && s.start > 0 && s.end > s.start
}

impl History {
    /// Читает историю и забирает отрезок, оборванный закрытием лаунчера (его ещё нет в сумме профиля).
    pub fn load(paths: &Paths, now: i64) -> (Self, Option<Span>) {
        let path = file(paths);
        let stored = read_small(&path)
            .and_then(|t| serde_json::from_str::<Stored>(&t).ok())
            .filter(|s| s.schema == SCHEMA);
        let mut history = match stored {
            Some(s) => Self {
                since: s.since,
                spans: s.spans.into_iter().filter(valid).collect(),
                live: None,
            },
            None => {
                // Непонятный файл не затираем: он остаётся рядом.
                if path.exists() {
                    let _ = std::fs::rename(&path, path.with_extension("json.old"));
                }
                Self { since: now, spans: Vec::new(), live: None }
            }
        };
        let torn = history.take_torn(paths, now);
        if torn.is_some() || !path.exists() {
            let _ = history.save(paths);
        }
        let _ = std::fs::remove_file(live_file(paths));
        (history, torn)
    }

    fn take_torn(&mut self, paths: &Paths, now: i64) -> Option<Span> {
        let mut span: Span = serde_json::from_str(&read_small(&live_file(paths))?).ok()?;
        // Игра могла идти и без лаунчера: последнюю строку журнала она пишет, когда закрывается.
        let log = paths.game_dir(&span.profile_id)?.join("logs").join("latest.log");
        let logged = std::fs::metadata(log).map(|m| mtime_ms(&m)).unwrap_or(0);
        if logged <= now {
            span.end = span.end.max(logged);
        }
        if !valid(&span) || span.end > now || span.end - span.start < MIN_SPAN_MS {
            return None;
        }
        self.push(span.clone());
        Some(span)
    }

    fn save(&self, paths: &Paths) -> Result<()> {
        let stored = Stored { schema: SCHEMA, since: self.since, spans: self.spans.clone() };
        net::write_atomic(&file(paths), serde_json::to_string(&stored)?.as_bytes())
    }

    fn push(&mut self, span: Span) {
        self.spans.push(span);
        let extra = self.spans.len().saturating_sub(MAX_SPANS);
        self.spans.drain(..extra);
    }

    fn save_live(&mut self, paths: &Paths) {
        let Some(live) = self.live.as_mut() else { return };
        live.saved_at = live.span.end;
        if let Ok(text) = serde_json::to_string(&live.span) {
            let _ = net::write_atomic(&live_file(paths), text.as_bytes());
        }
    }

    pub fn begin(&mut self, paths: &Paths, profile_id: &str, now: i64) {
        self.live = Some(Live {
            span: Span { profile_id: profile_id.to_string(), start: now, end: now },
            saved_at: now,
        });
        self.save_live(paths);
    }

    /// Игра всё ещё идёт. Если между проверками был сон компьютера, прошлый отрезок
    /// закрывается и возвращается, а счёт начинается заново.
    pub fn tick(&mut self, paths: &Paths, now: i64) -> Option<Span> {
        let live = self.live.as_mut()?;
        let gap = now - live.span.end;
        if (0..=MAX_GAP_MS).contains(&gap) {
            live.span.end = now;
            if now - live.saved_at >= SAVE_EVERY_MS {
                self.save_live(paths);
            }
            return None;
        }
        let id = live.span.profile_id.clone();
        let done = self.close(paths);
        self.begin(paths, &id, now);
        done
    }

    /// Игра закрылась.
    pub fn finish(&mut self, paths: &Paths, now: i64) -> Option<Span> {
        let before = self.tick(paths, now);
        // После сна новый отрезок ещё пуст, `close` его отбросит.
        self.close(paths).or(before)
    }

    fn close(&mut self, paths: &Paths) -> Option<Span> {
        let span = self.live.take()?.span;
        let long = span.end - span.start >= MIN_SPAN_MS;
        if long {
            self.push(span.clone());
            let _ = self.save(paths);
        }
        let _ = std::fs::remove_file(live_file(paths));
        long.then_some(span)
    }

    /// Профиль удалён: время остаётся в общем итоге, но id может достаться новому профилю.
    pub fn forget(&mut self, paths: &Paths, profile_id: &str) {
        let mut touched = false;
        for s in self.spans.iter_mut().filter(|s| s.profile_id == profile_id) {
            s.profile_id.clear();
            touched = true;
        }
        if touched {
            let _ = self.save(paths);
        }
    }

    pub fn view(&self) -> Playtime {
        let live = self.live.as_ref().map(|l| l.span.clone()).filter(|s| s.end > s.start);
        Playtime {
            since: self.since,
            live: live.is_some(),
            spans: self.spans.iter().cloned().chain(live).collect(),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::util::TempDir;

    const T: i64 = 1_800_000_000_000;
    const MIN: i64 = 60_000;

    fn setup() -> (TempDir, Paths) {
        let d = TempDir::new("playtime");
        let p = Paths::new(d.path().to_path_buf());
        (d, p)
    }

    fn span(id: &str, start: i64, end: i64) -> Span {
        Span { profile_id: id.into(), start, end }
    }

    /// Игра идёт от `from` до `to`, лаунчер проверяет её раз в 30 с.
    fn play(h: &mut History, paths: &Paths, from: i64, to: i64) {
        let mut now = from;
        while now < to {
            assert_eq!(h.tick(paths, now), None);
            now += 30_000;
        }
    }

    #[test]
    fn a_session_is_kept_across_restarts() {
        let (_d, paths) = setup();
        let (mut h, torn) = History::load(&paths, T);
        assert_eq!((torn, h.view()), (None, Playtime { since: T, spans: vec![], live: false }));
        h.begin(&paths, "default", T);
        play(&mut h, &paths, T, T + 10 * MIN);
        let shown = Playtime { since: T, spans: vec![span("default", T, T + 10 * MIN - 30_000)], live: true };
        assert_eq!(h.view(), shown, "идущая игра видна сразу");
        assert_eq!(h.finish(&paths, T + 10 * MIN), Some(span("default", T, T + 10 * MIN)));
        assert!(!live_file(&paths).exists());
        let (back, torn) = History::load(&paths, T + 99 * MIN);
        assert_eq!(torn, None);
        assert_eq!(back.view(), Playtime { since: T, spans: vec![span("default", T, T + 10 * MIN)], live: false });
    }

    #[test]
    fn sleep_is_not_play() {
        let (_d, paths) = setup();
        let (mut h, _) = History::load(&paths, T);
        h.begin(&paths, "default", T);
        play(&mut h, &paths, T, T + 5 * MIN);
        let seen = T + 5 * MIN - 30_000;
        let woke = T + 500 * MIN;
        assert_eq!(h.tick(&paths, woke), Some(span("default", T, seen)));
        play(&mut h, &paths, woke, woke + 3 * MIN);
        assert_eq!(h.finish(&paths, woke + 3 * MIN), Some(span("default", woke, woke + 3 * MIN)));
        assert_eq!(h.view().spans.iter().map(Span::secs).sum::<u64>(), 270 + 180);
    }

    #[test]
    fn a_game_closed_during_sleep_or_with_the_clock_moved_back() {
        let (_d, paths) = setup();
        let (mut h, _) = History::load(&paths, T);
        h.begin(&paths, "default", T);
        play(&mut h, &paths, T, T + 5 * MIN);
        assert_eq!(h.finish(&paths, T + 500 * MIN), Some(span("default", T, T + 5 * MIN - 30_000)));
        h.begin(&paths, "default", T + 600 * MIN);
        assert_eq!(h.tick(&paths, T + 601 * MIN), None);
        assert_eq!(h.tick(&paths, T + 550 * MIN), Some(span("default", T + 600 * MIN, T + 601 * MIN)));
        assert_eq!(h.finish(&paths, T + 551 * MIN), Some(span("default", T + 550 * MIN, T + 551 * MIN)));
        assert!(h.view().spans.iter().all(valid));
    }

    #[test]
    fn a_torn_session_comes_back_once() {
        let (_d, paths) = setup();
        let (mut h, _) = History::load(&paths, T);
        h.begin(&paths, "default", T);
        play(&mut h, &paths, T, T + 3 * MIN);
        drop(h);
        let (h, torn) = History::load(&paths, T + 60 * MIN);
        assert_eq!(torn, Some(span("default", T, T + 2 * MIN)), "до последней записи на диск");
        assert_eq!(h.view().spans, [span("default", T, T + 2 * MIN)]);
        let (h, torn) = History::load(&paths, T + 61 * MIN);
        assert_eq!((torn, h.view().spans.len()), (None, 1));
    }

    #[test]
    fn a_game_that_outlived_the_launcher_counts_to_its_last_log_line() {
        let (_d, paths) = setup();
        let now = crate::util::now_ms() + 5000;
        let start = now - 90 * MIN;
        let (mut h, _) = History::load(&paths, start);
        h.begin(&paths, "default", start);
        drop(h);
        let logs = paths.game_dir("default").unwrap().join("logs");
        std::fs::create_dir_all(&logs).unwrap();
        std::fs::write(logs.join("latest.log"), "Stopping!").unwrap();
        let torn = History::load(&paths, now).1.unwrap();
        assert_eq!(torn.start, start);
        assert!(torn.secs() >= 89 * 60, "{torn:?}");
    }

    #[test]
    fn instant_exits_and_broken_files_leave_no_trace() {
        let (_d, paths) = setup();
        let (mut h, _) = History::load(&paths, T);
        h.begin(&paths, "default", T);
        assert_eq!(h.finish(&paths, T + 400), None);
        assert!(h.view().spans.is_empty());
        std::fs::write(file(&paths), "{oops").unwrap();
        std::fs::write(live_file(&paths), r#"{"profileId":"../x","start":1,"end":9000}"#).unwrap();
        let (h, torn) = History::load(&paths, T + 5);
        assert_eq!((torn, h.view()), (None, Playtime { since: T + 5, spans: vec![], live: false }));
        assert_eq!(std::fs::read_to_string(paths.root.join("playtime.json.old")).unwrap(), "{oops");
    }

    #[test]
    fn a_deleted_profile_keeps_only_its_time() {
        let (_d, paths) = setup();
        let (mut h, _) = History::load(&paths, T);
        for (i, id) in ["pvp", "default"].into_iter().enumerate() {
            let at = T + i as i64 * 10 * MIN;
            h.begin(&paths, id, at);
            h.finish(&paths, at + MIN);
        }
        h.forget(&paths, "pvp");
        let ids: Vec<String> = History::load(&paths, T).0.view().spans.into_iter().map(|s| s.profile_id).collect();
        assert_eq!(ids, ["", "default"]);
    }

    #[test]
    fn the_oldest_go_first() {
        let (_d, paths) = setup();
        let (mut h, _) = History::load(&paths, T);
        for i in 0..MAX_SPANS as i64 + 3 {
            h.push(span("default", T + i * MIN, T + i * MIN + 5000));
        }
        assert_eq!((h.spans.len(), h.spans[0].start), (MAX_SPANS, T + 3 * MIN));
    }
}
