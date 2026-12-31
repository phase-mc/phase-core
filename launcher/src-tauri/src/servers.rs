//! Список серверов профиля (`servers.dat`): добавить, изменить, убрать, переставить.
//!
//! Файл правится по месту: чужие поля записей (значок, «принимать ресурспаки») и порядок полей остаются байт в байт.

use crate::error::{ApiError, ApiResult, ErrorCode};
use crate::{nbt, net};
use std::io;
use std::path::{Path, PathBuf};

pub const MAX_SERVERS: usize = 200;
const MAX_NAME: usize = 64;

/// Адрес для сравнения: без регистра и порта по умолчанию.
pub(crate) fn address_key(address: &str) -> String {
    let lower = address.trim().to_lowercase();
    lower.strip_suffix(":25565").map(String::from).unwrap_or(lower)
}

pub(crate) fn read_dat(path: &Path) -> anyhow::Result<(Vec<u8>, nbt::RawList)> {
    let meta = std::fs::symlink_metadata(path)?;
    if !meta.is_file() || meta.len() > 32 << 20 {
        anyhow::bail!("недопустимый файл");
    }
    let data = std::fs::read(path)?;
    let list = nbt::raw_list(&data, "servers")?;
    Ok((data, list))
}

/// Список профиля; файла нет — пустой корень, другая беда — ошибка, и файл остаётся как был.
pub(crate) fn read_own(game_dir: &Path) -> ApiResult<(Vec<u8>, nbt::RawList)> {
    let path = dat(game_dir);
    match std::fs::symlink_metadata(&path) {
        Err(e) if e.kind() == io::ErrorKind::NotFound => {
            Ok((vec![10, 0, 0, 0], nbt::RawList { root_end: 3, ..Default::default() }))
        }
        _ => read_dat(&path).map_err(|e| {
            ApiError::new(ErrorCode::Io, format!("Список серверов профиля не читается, он оставлен как есть: {e}"))
        }),
    }
}

pub(crate) fn dat(game_dir: &Path) -> PathBuf {
    game_dir.join("servers.dat")
}

/// Запись — тело структуры; разбираем как безымянный корень.
const ROOT: [u8; 3] = [10, 0, 0];

pub(crate) struct Entry {
    pub address: String,
    /// «Не из списка»: прямое подключение игра хранит со скрытым флагом.
    pub hidden: bool,
}

/// `None` — без адреса: такую запись не показываем и не трогаем.
pub(crate) fn entry(raw: &[u8]) -> Option<Entry> {
    let root = nbt::parse(&[&ROOT, raw].concat()).ok()?;
    let address = root.get("ip")?.as_str()?.trim().to_string();
    let valid = !address.is_empty() && address.len() <= 255 && !address.chars().any(char::is_control);
    let hidden = root.get("hidden").and_then(nbt::Nbt::as_i64).unwrap_or(0) != 0;
    valid.then_some(Entry { address, hidden })
}

/// Тот же файл с другими записями.
pub(crate) fn rebuild(data: &[u8], list: &nbt::RawList, items: &[Vec<u8>]) -> Vec<u8> {
    // Где начинается список и где он кончается в прежнем файле.
    let (head, tail) = match list.at {
        Some(at) => (at, list.items.last().map_or(at + 5, |r| r.end)),
        None => (list.root_end, list.root_end),
    };
    let mut out = data[..head].to_vec();
    if list.at.is_none() {
        out.push(9);
        nbt::write_string(&mut out, "servers");
    }
    out.push(10);
    out.extend((items.len() as i32).to_be_bytes());
    items.iter().for_each(|i| out.extend(i));
    out.extend(&data[tail..]);
    out
}

/// Адрес, который поймёт игра: имя (можно не латиницей), IPv4 или IPv6 в скобках, и порт.
pub fn check_address(address: &str) -> ApiResult<String> {
    let address = address.trim();
    let bad = || ApiError::invalid_input("Недопустимый адрес сервера");
    let port_ok = |p: &str| p.bytes().all(|b| b.is_ascii_digit()) && p.parse::<u16>().is_ok_and(|n| n > 0);
    if address.is_empty() || address.len() > 255 {
        return Err(bad());
    }
    let (host, port) = if let Some(rest) = address.strip_prefix('[') {
        let (host, after) = rest.split_once(']').ok_or_else(bad)?;
        host.parse::<std::net::Ipv6Addr>().map_err(|_| bad())?;
        (None, if after.is_empty() { None } else { Some(after.strip_prefix(':').ok_or_else(bad)?) })
    } else {
        let (host, port) = address.split_once(':').map_or((address, None), |(h, p)| (h, Some(p)));
        (Some(host), port)
    };
    let host_ok = host.is_none_or(|h| {
        !h.is_empty()
            && !h.starts_with(['-', '.'])
            && !h.contains("..")
            && h.chars().all(|c| c.is_alphanumeric() || matches!(c, '.' | '-' | '_'))
    });
    if !host_ok || port.is_some_and(|p| !port_ok(p)) {
        return Err(bad());
    }
    Ok(address.to_string())
}

/// Пустое имя — сам адрес.
fn check_name(name: &str, address: &str) -> ApiResult<String> {
    let name = name.trim();
    if name.chars().count() > MAX_NAME || name.chars().any(char::is_control) {
        return Err(ApiError::invalid_input("Недопустимое название сервера"));
    }
    Ok(if name.is_empty() { address.to_string() } else { name.to_string() })
}

fn new_entry(name: &str, address: &str) -> Vec<u8> {
    let mut out = Vec::new();
    for (key, value) in [("name", name), ("ip", address)] {
        out.push(8);
        nbt::write_string(&mut out, key);
        nbt::write_string(&mut out, value);
    }
    out.push(0);
    out
}

/// Строка `key` записи; остальное как было.
fn with_string(raw: &[u8], key: &str, value: &str) -> anyhow::Result<Vec<u8>> {
    let mut text = Vec::new();
    nbt::write_string(&mut text, value);
    let full = [&ROOT, raw].concat();
    Ok(match nbt::raw_string(&full, &[key])? {
        Some(at) => [&full[ROOT.len()..at.start], &text, &full[at.end..]].concat(),
        None => {
            let mut head = vec![8];
            nbt::write_string(&mut head, key);
            [&head, &text, raw].concat()
        }
    })
}

/// Читает список, даёт его поправить и записывает. Вызывать, когда профиль не в игре: она пишет этот файл сама.
fn edit(game_dir: &Path, change: impl FnOnce(&mut Vec<Vec<u8>>) -> ApiResult<()>) -> ApiResult<()> {
    let (data, list) = read_own(game_dir)?;
    let mut items: Vec<Vec<u8>> = list.items.iter().map(|r| data[r.clone()].to_vec()).collect();
    change(&mut items)?;
    let out = rebuild(&data, &list, &items);
    if out != data {
        net::write_atomic(&dat(game_dir), &out)?;
    }
    Ok(())
}

/// Запись, которую игрок видел: место и адрес. Файл мог измениться с тех пор.
fn locate(items: &[Vec<u8>], index: usize, address: &str) -> ApiResult<usize> {
    let same = items.get(index).and_then(|raw| entry(raw)).is_some_and(|e| e.address == address);
    same.then_some(index).ok_or_else(|| ApiError::not_found("Список серверов изменился. Открой его заново"))
}

/// Другая видимая запись с этим адресом.
fn ensure_new(items: &[Vec<u8>], address: &str, except: Option<usize>) -> ApiResult<()> {
    let key = address_key(address);
    let taken = items.iter().enumerate().any(|(i, raw)| {
        Some(i) != except && entry(raw).is_some_and(|e| !e.hidden && address_key(&e.address) == key)
    });
    if taken {
        return Err(ApiError::invalid_input("Этот сервер уже есть в списке"));
    }
    Ok(())
}

pub fn add(game_dir: &Path, name: &str, address: &str) -> ApiResult<()> {
    let address = check_address(address)?;
    let name = check_name(name, &address)?;
    edit(game_dir, |items| {
        ensure_new(items, &address, None)?;
        // Игра держит недавнее прямое подключение скрытой записью: теперь сервер есть в списке, и она лишняя.
        let key = address_key(&address);
        items.retain(|raw| !entry(raw).is_some_and(|e| e.hidden && address_key(&e.address) == key));
        if items.len() >= MAX_SERVERS {
            return Err(ApiError::invalid_input("В списке слишком много серверов"));
        }
        // Скрытые записи игра держит в конце.
        let at = items.iter().rposition(|raw| !entry(raw).is_some_and(|e| e.hidden)).map_or(0, |i| i + 1);
        items.insert(at, new_entry(&name, &address));
        Ok(())
    })
}

pub fn update(game_dir: &Path, index: usize, was: &str, name: &str, address: &str) -> ApiResult<()> {
    let address = check_address(address)?;
    let name = check_name(name, &address)?;
    edit(game_dir, |items| {
        let at = locate(items, index, was)?;
        ensure_new(items, &address, Some(at))?;
        items[at] = with_string(&with_string(&items[at], "name", &name)?, "ip", &address)?;
        Ok(())
    })
}

pub fn remove(game_dir: &Path, index: usize, was: &str) -> ApiResult<()> {
    edit(game_dir, |items| {
        let at = locate(items, index, was)?;
        items.remove(at);
        Ok(())
    })
}

/// Ставит запись на место `to` (номер в файле), остальные сдвигаются.
pub fn reorder(game_dir: &Path, index: usize, was: &str, to: usize) -> ApiResult<()> {
    edit(game_dir, |items| {
        let at = locate(items, index, was)?;
        if to >= items.len() {
            return Err(ApiError::invalid_input("Недопустимое место в списке"));
        }
        let one = items.remove(at);
        items.insert(to, one);
        Ok(())
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::nbt::tests::{named, s};
    use crate::util::TempDir;
    use crate::worlds::list_servers;

    /// Запись со значком, флагом ресурспаков и, если надо, скрытая.
    fn raw(name: &str, ip: &str, hidden: bool) -> Vec<u8> {
        let mut b = Vec::new();
        named(&mut b, 8, "icon");
        s(&mut b, "AAAA");
        named(&mut b, 8, "name");
        s(&mut b, name);
        named(&mut b, 8, "ip");
        s(&mut b, ip);
        named(&mut b, 1, "acceptTextures");
        b.push(1);
        if hidden {
            named(&mut b, 1, "hidden");
            b.push(1);
        }
        b.push(0);
        b
    }

    fn file(items: &[Vec<u8>]) -> Vec<u8> {
        let mut b = Vec::new();
        named(&mut b, 10, "");
        named(&mut b, 9, "servers");
        b.push(10);
        b.extend((items.len() as i32).to_be_bytes());
        items.iter().for_each(|i| b.extend(i));
        named(&mut b, 3, "after");
        b.extend(7i32.to_be_bytes());
        b.push(0);
        b
    }

    fn names(d: &TempDir) -> Vec<(usize, String, String)> {
        list_servers(d.path()).into_iter().map(|s| (s.index, s.name, s.address)).collect()
    }

    fn seen(list: &[(usize, &str, &str)]) -> Vec<(usize, String, String)> {
        list.iter().map(|(i, n, a)| (*i, n.to_string(), a.to_string())).collect()
    }

    #[test]
    fn adds_to_an_absent_list_and_reads_it_back() {
        let d = TempDir::new("srv-add");
        add(d.path(), " Дом 🏠 ", " play.example.com ").unwrap();
        add(d.path(), "", "сервер.рф:25570").unwrap();
        assert_eq!(names(&d), seen(&[(0, "Дом 🏠", "play.example.com"), (1, "сервер.рф:25570", "сервер.рф:25570")]));
        // тот же сервер под другой записью адреса
        assert!(add(d.path(), "x", "PLAY.example.com:25565").is_err());
        assert_eq!(names(&d).len(), 2);
    }

    #[test]
    fn edits_only_what_was_asked() {
        let d = TempDir::new("srv-edit");
        let path = dat(d.path());
        std::fs::write(&path, file(&[raw("A", "a.net", false), raw("B", "b.net", false)])).unwrap();
        update(d.path(), 1, "b.net", "Б", "b.org:1").unwrap();
        assert_eq!(std::fs::read(&path).unwrap(), file(&[raw("A", "a.net", false), raw("Б", "b.org:1", false)]));
        // чужое место и чужой адрес
        for (i, was) in [(0, "b.org:1"), (1, "b.net"), (9, "a.net")] {
            assert_eq!(update(d.path(), i, was, "x", "x.net").unwrap_err().code, ErrorCode::NotFound);
            assert_eq!(remove(d.path(), i, was).unwrap_err().code, ErrorCode::NotFound);
        }
        assert!(update(d.path(), 1, "b.org:1", "x", "a.net").is_err());
        reorder(d.path(), 1, "b.org:1", 0).unwrap();
        assert!(reorder(d.path(), 0, "b.org:1", 2).is_err());
        assert_eq!(std::fs::read(&path).unwrap(), file(&[raw("Б", "b.org:1", false), raw("A", "a.net", false)]));
        remove(d.path(), 0, "b.org:1").unwrap();
        remove(d.path(), 0, "a.net").unwrap();
        assert_eq!(std::fs::read(&path).unwrap(), file(&[]));
        add(d.path(), "C", "c.net").unwrap();
        assert_eq!(names(&d), seen(&[(0, "C", "c.net")]));
    }

    #[test]
    fn hidden_entries_stay_last_and_give_way() {
        let d = TempDir::new("srv-hidden");
        std::fs::write(dat(d.path()), file(&[raw("A", "a.net", false), raw("x", "h.net", true), raw("y", "k.net", true)])).unwrap();
        add(d.path(), "H", "h.net").unwrap();
        let (data, list) = read_own(d.path()).unwrap();
        let all: Vec<_> = list.items.iter().map(|r| entry(&data[r.clone()]).unwrap()).map(|e| (e.address, e.hidden)).collect();
        assert_eq!(all, [("a.net".to_string(), false), ("h.net".to_string(), false), ("k.net".to_string(), true)]);
    }

    #[test]
    fn broken_list_is_left_alone() {
        let d = TempDir::new("srv-broken");
        std::fs::write(dat(d.path()), b"garbage").unwrap();
        assert!(add(d.path(), "A", "a.net").is_err());
        assert_eq!(std::fs::read(dat(d.path())).unwrap(), b"garbage");
    }

    #[test]
    fn addresses() {
        for ok in ["a.net", "a_b.net:1", "127.0.0.1:65535", "[::1]", "[::1]:25565", "сервер.рф", "localhost"] {
            assert_eq!(check_address(ok).unwrap(), ok);
        }
        for bad in ["", "a b", "a.net:", "a.net:0", "a.net:65536", "a:b:c", "-a.net", "a..b", ".a", "[::1", "[x]", "[::1]x", "http://a.net", "a\u{7}"] {
            assert!(check_address(bad).is_err(), "{bad}");
        }
    }
}
