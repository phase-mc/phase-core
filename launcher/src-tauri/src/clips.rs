//! Клипы профилей: их пишет мод (`<gameDir>/clips/*.mp4`), лаунчер показывает, проигрывает и удаляет.

use crate::error::{ApiError, ApiResult, ErrorCode};
use crate::paths::is_safe_file_name;
use crate::screenshots::mtime_ms;
use serde::Serialize;
use std::borrow::Cow;
use std::io::{Read, Seek, SeekFrom};
use std::path::{Path, PathBuf};
use tauri::http::{header, Request, Response, StatusCode};

/// Схема адресов видео: `clip://localhost/<профиль>/<файл>`, в Windows — `http://clip.localhost/…`.
pub const SCHEME: &str = "clip";
const MAX_LIMIT: usize = 200;
/// Больше за один ответ не отдаём: плеер сам просит следующий кусок, а файл целиком в памяти не нужен.
const MAX_CHUNK: u64 = 2 << 20;
/// Заголовок фильма у минутного клипа — десятки килобайт.
const MAX_MOOV: u64 = 4 << 20;
/// Сколько верхних блоков файла смотреть в поисках `moov`.
const MAX_BOXES: usize = 64;

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ClipInfo {
    pub profile_id: String,
    pub file: String,
    /// Время изменения файла, мс.
    pub taken_at: i64,
    /// Длина, мс; 0 — файл не разобрался.
    pub duration_ms: u64,
    pub width: u32,
    pub height: u32,
    pub size_bytes: u64,
}

/// Недописанный клип называется `….mp4.part` и сюда не попадает.
fn is_clip_name(name: &str) -> bool {
    is_safe_file_name(name) && name.to_ascii_lowercase().ends_with(".mp4")
}

/// Клипы одной папки игры, новые первыми (заголовки читаются только у попавших в `limit`).
pub fn list(profile_id: &str, game_dir: &Path, limit: usize) -> Vec<ClipInfo> {
    let dir = game_dir.join("clips");
    let mut found: Vec<(i64, String, u64)> = Vec::new();
    for e in std::fs::read_dir(&dir).into_iter().flatten().flatten() {
        let name = e.file_name().to_string_lossy().to_string();
        if !is_clip_name(&name) {
            continue;
        }
        let Ok(meta) = std::fs::symlink_metadata(e.path()) else { continue };
        if meta.is_file() {
            found.push((mtime_ms(&meta), name, meta.len()));
        }
    }
    found.sort_by(|a, b| b.0.cmp(&a.0).then_with(|| b.1.cmp(&a.1)));
    found.truncate(limit.clamp(1, MAX_LIMIT));
    found
        .into_iter()
        .map(|(taken_at, file, size_bytes)| {
            let head = std::fs::File::open(dir.join(&file)).ok().and_then(|mut f| movie_head(&mut f)).unwrap_or_default();
            ClipInfo {
                profile_id: profile_id.to_string(),
                file,
                taken_at,
                duration_ms: head.duration_ms,
                width: head.width,
                height: head.height,
                size_bytes,
            }
        })
        .collect()
}

#[derive(Default, Debug, PartialEq)]
struct MovieHead {
    duration_ms: u64,
    width: u32,
    height: u32,
}

/// Длина и размер кадра из `moov` (`mvhd` и первая дорожка с картинкой).
fn movie_head(src: &mut (impl Read + Seek)) -> Option<MovieHead> {
    let end = src.seek(SeekFrom::End(0)).ok()?;
    let mut at = 0u64;
    for _ in 0..MAX_BOXES {
        src.seek(SeekFrom::Start(at)).ok()?;
        let mut head = [0u8; 16];
        src.read_exact(&mut head[..8]).ok()?;
        let (mut size, mut skip) = (u64::from(be32(&head, 0)?), 8);
        if size == 1 {
            src.read_exact(&mut head[8..]).ok()?;
            size = be64(&head, 8)?;
            skip = 16;
        } else if size == 0 {
            size = end - at;
        }
        if size < skip || size > end - at {
            return None;
        }
        if &head[4..8] == b"moov" {
            if size > MAX_MOOV {
                return None;
            }
            let mut body = Vec::new();
            src.take(size - skip).read_to_end(&mut body).ok()?;
            return parse_moov(&body);
        }
        at += size;
        if at >= end {
            return None;
        }
    }
    None
}

fn parse_moov(body: &[u8]) -> Option<MovieHead> {
    let mvhd = boxes(body).find(|(kind, _)| kind == b"mvhd")?.1;
    let (scale, units) = match mvhd.first()? {
        0 => (be32(mvhd, 12)?, u64::from(be32(mvhd, 16)?)),
        _ => (be32(mvhd, 20)?, be64(mvhd, 24)?),
    };
    let duration_ms = units.saturating_mul(1000).checked_div(u64::from(scale))?;
    // Размер — последние 8 байт `tkhd`, числа 16.16; у звуковой дорожки там нули.
    let (width, height) = boxes(body)
        .filter(|(kind, _)| kind == b"trak")
        .filter_map(|(_, trak)| {
            let tkhd = boxes(trak).find(|(kind, _)| kind == b"tkhd")?.1;
            let at = tkhd.len().checked_sub(8)?;
            Some((be32(tkhd, at)? >> 16, be32(tkhd, at + 4)? >> 16))
        })
        .find(|(w, h)| *w > 0 && *h > 0)
        .unwrap_or_default();
    Some(MovieHead { duration_ms, width, height })
}

/// Вложенные блоки: тип и содержимое. На первом же неверном размере обход заканчивается.
fn boxes(mut data: &[u8]) -> impl Iterator<Item = ([u8; 4], &[u8])> {
    std::iter::from_fn(move || {
        let size = be32(data, 0)? as usize;
        let kind: [u8; 4] = data.get(4..8)?.try_into().ok()?;
        let body = data.get(8..size)?;
        data = &data[size..];
        Some((kind, body))
    })
}

fn be32(data: &[u8], at: usize) -> Option<u32> {
    Some(u32::from_be_bytes(data.get(at..at.checked_add(4)?)?.try_into().ok()?))
}

fn be64(data: &[u8], at: usize) -> Option<u64> {
    Some(u64::from_be_bytes(data.get(at..at.checked_add(8)?)?.try_into().ok()?))
}

/// Путь к существующему клипу: имя без обхода папок, `.mp4`, обычный файл.
pub fn file_path(game_dir: &Path, file: &str) -> ApiResult<PathBuf> {
    if !is_clip_name(file) {
        return Err(ApiError::invalid_input("Недопустимое имя файла"));
    }
    let path = game_dir.join("clips").join(file);
    match std::fs::symlink_metadata(&path) {
        Ok(meta) if meta.is_file() => Ok(path),
        _ => Err(ApiError::not_found("Клип не найден")),
    }
}

/// Убирает клип в корзину (`recycle`) и проверяет, что на месте его не осталось.
pub fn delete(game_dir: &Path, file: &str, recycle: impl FnOnce(&Path) -> ApiResult<()>) -> ApiResult<()> {
    let path = file_path(game_dir, file)?;
    recycle(&path)?;
    if path.symlink_metadata().is_ok() {
        return Err(ApiError::new(ErrorCode::Io, "Клип не удалён"));
    }
    Ok(())
}

/// Вертикальная копия клипа, которую собрало окно: `<клип>-vertical.mp4` рядом, при повторе — `_1`, `_2`…
/// Пишется через временный файл, поэтому обрыв не оставит в списке половину видео.
pub fn save_vertical(game_dir: &Path, file: &str, data: &[u8]) -> ApiResult<String> {
    let source = file_path(game_dir, file)?;
    if data.get(4..8) != Some(b"ftyp".as_slice()) || movie_head(&mut std::io::Cursor::new(data)).is_none() {
        return Err(ApiError::invalid_input("Это не видео MP4"));
    }
    let stem = source.file_stem().map(|s| s.to_string_lossy().to_string()).unwrap_or_default();
    let dir = game_dir.join("clips");
    let name = (0..1000)
        .map(|n| if n == 0 { format!("{stem}-vertical.mp4") } else { format!("{stem}-vertical_{n}.mp4") })
        .find(|n| std::fs::symlink_metadata(dir.join(n)).is_err())
        .ok_or_else(|| ApiError::new(ErrorCode::Io, "Слишком много копий этого клипа"))?;
    if !is_clip_name(&name) {
        return Err(ApiError::invalid_input("Недопустимое имя файла"));
    }
    crate::net::write_atomic(&dir.join(&name), data)?;
    Ok(name)
}

/// Профиль и файл из адреса видео; само имя проверяет `file_path`.
fn target(path: &str) -> Option<(String, String)> {
    let path = percent_encoding::percent_decode_str(path.strip_prefix('/')?).decode_utf8().ok()?;
    let (profile, file) = path.split_once('/')?;
    Some((profile.to_string(), file.to_string()))
}

/// Первый и последний байт ответа. Без `Range` — с начала файла; `None` — такого куска нет.
fn range(value: Option<&str>, len: u64) -> Option<(u64, u64)> {
    let last = len.checked_sub(1)?;
    let (start, end) = match value {
        None => (0, last),
        Some(v) => {
            let (a, b) = v.trim().strip_prefix("bytes=")?.split_once('-')?;
            match (a.trim(), b.trim()) {
                ("", tail) => (len - tail.parse::<u64>().ok().filter(|n| *n > 0)?.min(len), last),
                (a, "") => (a.parse().ok()?, last),
                (a, b) => (a.parse().ok()?, b.parse::<u64>().ok()?.min(last)),
            }
        }
    };
    (start <= end).then(|| (start, end.min(start + MAX_CHUNK - 1)))
}

/// Ответ плееру: всегда кусок файла (206), даже если `Range` не прислали.
/// Чужим страницам адрес недоступен — схема живёт только в окне лаунчера, поэтому источник не проверяется.
pub fn serve(request: &Request<Vec<u8>>, game_dir: impl FnOnce(&str) -> Option<PathBuf>) -> Response<Cow<'static, [u8]>> {
    let fail = |status: StatusCode| Response::builder().status(status).body(Cow::default()).expect("ответ без тела");
    let Some((profile, file)) = target(request.uri().path()) else { return fail(StatusCode::BAD_REQUEST) };
    let Some(path) = game_dir(&profile).and_then(|dir| file_path(&dir, &file).ok()) else {
        return fail(StatusCode::NOT_FOUND);
    };
    let Ok(mut src) = std::fs::File::open(path) else { return fail(StatusCode::NOT_FOUND) };
    let Ok(len) = src.metadata().map(|m| m.len()) else { return fail(StatusCode::NOT_FOUND) };
    let wanted = request.headers().get(header::RANGE).map(|v| v.to_str().unwrap_or(""));
    let Some((start, end)) = range(wanted, len) else {
        return Response::builder()
            .status(StatusCode::RANGE_NOT_SATISFIABLE)
            .header(header::CONTENT_RANGE, format!("bytes */{len}"))
            .body(Cow::default())
            .expect("ответ без тела");
    };
    let mut body = vec![0; (end - start + 1) as usize];
    if src.seek(SeekFrom::Start(start)).and_then(|_| src.read_exact(&mut body)).is_err() {
        return fail(StatusCode::INTERNAL_SERVER_ERROR);
    }
    Response::builder()
        .status(StatusCode::PARTIAL_CONTENT)
        .header(header::CONTENT_TYPE, "video/mp4")
        .header(header::ACCEPT_RANGES, "bytes")
        .header(header::CONTENT_RANGE, format!("bytes {start}-{end}/{len}"))
        .header(header::CONTENT_LENGTH, body.len())
        .header(header::CACHE_CONTROL, "no-store")
        // Кадр для обложки рисуется на canvas, без этого заголовка его не прочитать.
        .header(header::ACCESS_CONTROL_ALLOW_ORIGIN, "*")
        .body(body.into())
        .expect("заголовки из чисел и констант")
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::util::TempDir;
    use std::io::Cursor;

    fn mp4_box(kind: &[u8; 4], body: &[u8]) -> Vec<u8> {
        [&(body.len() as u32 + 8).to_be_bytes()[..], kind, body].concat()
    }

    fn track(width: u32, height: u32) -> Vec<u8> {
        let mut tkhd = vec![0; 76];
        tkhd.extend((width << 16).to_be_bytes());
        tkhd.extend((height << 16).to_be_bytes());
        mp4_box(b"trak", &mp4_box(b"tkhd", &tkhd))
    }

    fn movie(ms: u32) -> Vec<u8> {
        let mut mvhd = vec![0; 100];
        mvhd[12..16].copy_from_slice(&1000u32.to_be_bytes());
        mvhd[16..20].copy_from_slice(&ms.to_be_bytes());
        [mp4_box(b"mvhd", &mvhd), track(0, 0), track(1920, 1080)].concat()
    }

    fn clip(ms: u32) -> Vec<u8> {
        [mp4_box(b"ftyp", b"isom"), mp4_box(b"moov", &movie(ms)), mp4_box(b"mdat", &[7; 5000])].concat()
    }

    #[test]
    fn lists_newest_first_and_skips_unfinished_files() {
        let d = TempDir::new("clips");
        assert!(list("default", d.path(), 10).is_empty());
        let dir = d.path().join("clips");
        std::fs::create_dir_all(dir.join("folder.mp4")).unwrap();
        std::fs::write(dir.join("a.mp4"), clip(30_400)).unwrap();
        std::thread::sleep(std::time::Duration::from_millis(30));
        std::fs::write(dir.join("b.mp4"), b"not a movie").unwrap();
        std::fs::write(dir.join("c.mp4.part"), clip(1)).unwrap();
        let l = list("default", d.path(), 10);
        assert_eq!(l.iter().map(|c| c.file.as_str()).collect::<Vec<_>>(), ["b.mp4", "a.mp4"]);
        assert_eq!((l[1].duration_ms, l[1].width, l[1].height), (30_400, 1920, 1080));
        assert_eq!((l[0].duration_ms, l[0].width, l[0].size_bytes), (0, 0, 11));
        assert_eq!(list("default", d.path(), 1).len(), 1);
        let v = serde_json::to_value(&l[1]).unwrap();
        assert!(v["profileId"] == "default" && v["durationMs"] == 30_400 && v["takenAt"].as_i64().unwrap() > 0);
    }

    #[test]
    fn saves_vertical_copy_next_to_the_clip() {
        let d = TempDir::new("clips-vertical");
        let dir = d.path().join("clips");
        std::fs::create_dir_all(&dir).unwrap();
        std::fs::write(dir.join("a.mp4"), clip(1000)).unwrap();
        assert_eq!(save_vertical(d.path(), "a.mp4", &clip(500)).unwrap(), "a-vertical.mp4");
        assert_eq!(save_vertical(d.path(), "a.mp4", &clip(700)).unwrap(), "a-vertical_1.mp4");
        assert_eq!(std::fs::read(dir.join("a-vertical.mp4")).unwrap(), clip(500));
        for (file, data) in [("a.mp4", b"not a movie".to_vec()), ("b.mp4", clip(1)), ("../a.mp4", clip(1)), ("a.exe", clip(1))] {
            assert!(save_vertical(d.path(), file, &data).is_err(), "{file}");
        }
        assert_eq!(std::fs::read_dir(&dir).unwrap().count(), 3);
    }

    #[test]
    fn movie_head_survives_any_damage() {
        let good = clip(1500);
        let head = |b: &[u8]| movie_head(&mut Cursor::new(b));
        assert_eq!(head(&good), Some(MovieHead { duration_ms: 1500, width: 1920, height: 1080 }));
        // moov в конце и 64-битный размер блока
        let mut long = mp4_box(b"ftyp", b"isom");
        long.extend([&1u32.to_be_bytes()[..], b"mdat", &24u64.to_be_bytes(), &[0; 8]].concat());
        long.extend(mp4_box(b"moov", &movie(2000)));
        assert_eq!(head(&long).unwrap().duration_ms, 2000);
        // обрыв и порча в любом месте не роняют разбор
        for n in 0..good.len() {
            head(&good[..n]);
        }
        for at in 0..400 {
            for value in [0, 1, 0x7f, 0xff] {
                let mut bad = good.clone();
                bad[at] = value;
                head(&bad);
            }
        }
    }

    #[test]
    fn ranges_are_cut_to_the_file_and_the_chunk() {
        assert_eq!(range(None, 10), Some((0, 9)));
        assert_eq!(range(Some("bytes=0-"), 10), Some((0, 9)));
        assert_eq!(range(Some("bytes=4-6"), 10), Some((4, 6)));
        assert_eq!(range(Some("bytes=4-600"), 10), Some((4, 9)));
        assert_eq!(range(Some("bytes=-3"), 10), Some((7, 9)));
        assert_eq!(range(Some("bytes=-30"), 10), Some((0, 9)));
        assert_eq!(range(Some("bytes=5-"), 3 * MAX_CHUNK), Some((5, MAX_CHUNK + 4)));
        for bad in ["bytes=10-", "bytes=6-4", "bytes=-0", "bytes=a-b", "bytes=1-2,4-5", "items=0-1", "bytes=-", ""] {
            assert_eq!(range(Some(bad), 10), None, "{bad}");
        }
        assert_eq!(range(None, 0), None);
        assert_eq!(range(Some("bytes=18446744073709551615-"), 10), None);
    }

    #[test]
    fn serves_only_clips_of_a_known_profile() {
        let d = TempDir::new("clip-serve");
        std::fs::create_dir_all(d.path().join("clips")).unwrap();
        std::fs::write(d.path().join("clips").join("мой клип.mp4"), b"0123456789").unwrap();
        std::fs::write(d.path().join("clips").join("half.mp4.part"), b"x").unwrap();
        std::fs::write(d.path().join("out.mp4"), b"secret").unwrap();
        let get = |path: &str, wanted: Option<&str>| {
            let mut r = Request::builder().uri(format!("http://clip.localhost{path}"));
            if let Some(v) = wanted {
                r = r.header(header::RANGE, v);
            }
            serve(&r.body(Vec::new()).unwrap(), |id| (id == "default").then(|| d.path().to_path_buf()))
        };
        // Имя приходит закодированным целиком, вместе с разделителем.
        let name = "default%2F%D0%BC%D0%BE%D0%B9%20%D0%BA%D0%BB%D0%B8%D0%BF.mp4";
        let r = get(&format!("/{name}"), Some("bytes=2-4"));
        assert_eq!((r.status(), &r.body()[..]), (StatusCode::PARTIAL_CONTENT, &b"234"[..]));
        assert_eq!(r.headers()[header::CONTENT_RANGE], "bytes 2-4/10");
        assert_eq!(get(&format!("/{name}"), None).body().len(), 10);
        assert_eq!(get(&format!("/{name}"), Some("bytes=10-")).status(), StatusCode::RANGE_NOT_SATISFIABLE);
        for bad in ["/default/half.mp4.part", "/default/..%2Fout.mp4", "/default/%2E%2E%5Cout.mp4", "/default/no.mp4", "/other/a.mp4", "/default/"] {
            assert_eq!(get(bad, None).status(), StatusCode::NOT_FOUND, "{bad}");
        }
        for bad in ["/", "/default", "/%FF/a.mp4"] {
            assert_eq!(get(bad, None).status(), StatusCode::BAD_REQUEST, "{bad}");
        }
    }

    #[test]
    fn only_an_existing_clip_is_deleted() {
        let d = TempDir::new("clip-delete");
        let dir = d.path().join("clips");
        std::fs::create_dir_all(dir.join("folder.mp4")).unwrap();
        std::fs::write(dir.join("a.mp4"), b"x").unwrap();
        std::fs::write(dir.join("a.mp4.part"), b"x").unwrap();
        std::fs::write(d.path().join("out.mp4"), b"x").unwrap();
        let code = |file: &str| delete(d.path(), file, |_| panic!("до корзины не доходит")).unwrap_err().code;
        for bad in ["", "..", "../out.mp4", "..\\out.mp4", "C:\\a.mp4", "a.mp4.part", ".a.mp4"] {
            assert_eq!(code(bad), ErrorCode::InvalidInput, "{bad}");
        }
        for missing in ["no.mp4", "folder.mp4"] {
            assert_eq!(code(missing), ErrorCode::NotFound, "{missing}");
        }
        assert_eq!(delete(d.path(), "a.mp4", |_| Ok(())).unwrap_err().code, ErrorCode::Io);
        delete(d.path(), "a.mp4", |p| Ok(std::fs::remove_file(p)?)).unwrap();
        assert!(!dir.join("a.mp4").exists() && d.path().join("out.mp4").exists());
    }
}
