//! Небольшой разборщик NBT (Java Edition): `level.dat` (gzip) и `servers.dat`.

use anyhow::{bail, Result};
use std::collections::BTreeMap;
use std::io::Read;
use std::path::Path;

const MAX_DEPTH: usize = 32;
const MAX_UNPACKED: u64 = 16 << 20;

#[derive(Debug, Clone, PartialEq)]
pub enum Nbt {
    Byte(i8),
    Short(i16),
    Int(i32),
    Long(i64),
    Float(f32),
    Double(f64),
    ByteArray(Vec<u8>),
    String(String),
    List(Vec<Nbt>),
    Compound(BTreeMap<String, Nbt>),
    IntArray(Vec<i32>),
    LongArray(Vec<i64>),
}

impl Nbt {
    pub fn get(&self, key: &str) -> Option<&Nbt> {
        match self {
            Nbt::Compound(m) => m.get(key),
            _ => None,
        }
    }
    pub fn as_str(&self) -> Option<&str> {
        match self {
            Nbt::String(s) => Some(s),
            _ => None,
        }
    }
    /// Любое целое (byte/short/int/long).
    pub fn as_i64(&self) -> Option<i64> {
        match self {
            Nbt::Byte(v) => Some(*v as i64),
            Nbt::Short(v) => Some(*v as i64),
            Nbt::Int(v) => Some(*v as i64),
            Nbt::Long(v) => Some(*v),
            _ => None,
        }
    }
    pub fn as_list(&self) -> Option<&[Nbt]> {
        match self {
            Nbt::List(v) => Some(v),
            _ => None,
        }
    }
}

struct Reader<'a> {
    data: &'a [u8],
    pos: usize,
}

impl<'a> Reader<'a> {
    fn take(&mut self, n: usize) -> Result<&'a [u8]> {
        let end = self.pos.checked_add(n).filter(|e| *e <= self.data.len());
        let Some(end) = end else { bail!("NBT оборван") };
        let s = &self.data[self.pos..end];
        self.pos = end;
        Ok(s)
    }
    fn u8(&mut self) -> Result<u8> {
        Ok(self.take(1)?[0])
    }
    fn u16(&mut self) -> Result<u16> {
        Ok(u16::from_be_bytes(self.take(2)?.try_into()?))
    }
    fn i32(&mut self) -> Result<i32> {
        Ok(i32::from_be_bytes(self.take(4)?.try_into()?))
    }
    fn i64(&mut self) -> Result<i64> {
        Ok(i64::from_be_bytes(self.take(8)?.try_into()?))
    }
    fn string(&mut self) -> Result<String> {
        let n = self.u16()? as usize;
        Ok(String::from_utf8_lossy(self.take(n)?).into_owned())
    }
    /// Длина массива/списка: не больше, чем осталось байт (каждый элемент ≥ 1 байта).
    fn len(&mut self, elem: usize) -> Result<usize> {
        let n = self.i32()?;
        if n < 0 {
            return Ok(0);
        }
        let n = n as usize;
        if n.saturating_mul(elem.max(1)) > self.data.len() - self.pos {
            bail!("NBT: некорректная длина");
        }
        Ok(n)
    }

    fn payload(&mut self, tag: u8, depth: usize) -> Result<Nbt> {
        if depth > MAX_DEPTH {
            bail!("NBT: слишком глубокая вложенность");
        }
        Ok(match tag {
            1 => Nbt::Byte(self.u8()? as i8),
            2 => Nbt::Short(self.u16()? as i16),
            3 => Nbt::Int(self.i32()?),
            4 => Nbt::Long(self.i64()?),
            5 => Nbt::Float(f32::from_bits(self.i32()? as u32)),
            6 => Nbt::Double(f64::from_bits(self.i64()? as u64)),
            7 => {
                let n = self.len(1)?;
                Nbt::ByteArray(self.take(n)?.to_vec())
            }
            8 => Nbt::String(self.string()?),
            9 => {
                let elem = self.u8()?;
                let n = self.len(1)?;
                if elem == 0 && n > 0 {
                    bail!("NBT: список из End");
                }
                let mut v = Vec::with_capacity(n.min(1024));
                for _ in 0..n {
                    v.push(self.payload(elem, depth + 1)?);
                }
                Nbt::List(v)
            }
            10 => {
                let mut m = BTreeMap::new();
                loop {
                    let t = self.u8()?;
                    if t == 0 {
                        break;
                    }
                    let name = self.string()?;
                    m.insert(name, self.payload(t, depth + 1)?);
                }
                Nbt::Compound(m)
            }
            11 => {
                let n = self.len(4)?;
                let mut v = Vec::with_capacity(n);
                for _ in 0..n {
                    v.push(self.i32()?);
                }
                Nbt::IntArray(v)
            }
            12 => {
                let n = self.len(8)?;
                let mut v = Vec::with_capacity(n);
                for _ in 0..n {
                    v.push(self.i64()?);
                }
                Nbt::LongArray(v)
            }
            t => bail!("NBT: неизвестный тег {t}"),
        })
    }
}

/// Корневой тег (должен быть Compound); gzip распознаётся по сигнатуре.
pub fn parse(bytes: &[u8]) -> Result<Nbt> {
    let unpacked;
    let data: &[u8] = if bytes.starts_with(&[0x1f, 0x8b]) {
        let mut out = Vec::new();
        flate2::read::GzDecoder::new(bytes).take(MAX_UNPACKED + 1).read_to_end(&mut out)?;
        if out.len() as u64 > MAX_UNPACKED {
            bail!("NBT слишком большой");
        }
        unpacked = out;
        &unpacked
    } else {
        bytes
    };
    let mut r = Reader { data, pos: 0 };
    if r.u8()? != 10 {
        bail!("NBT: корень не Compound");
    }
    let _name = r.string()?;
    r.payload(10, 0)
}

/// Где в несжатом NBT лежит список корня: для дописывания элементов без пересборки файла —
/// всё остальное (порядок полей, строки в кодировке Java) остаётся байт в байт.
#[derive(Debug, Default, PartialEq)]
pub struct RawList {
    /// Байт типа элементов; за ним — длина и сами элементы. `None` — списка нет.
    pub at: Option<usize>,
    pub items: Vec<std::ops::Range<usize>>,
    /// Закрывающий тег корня.
    pub root_end: usize,
}

/// Список структур `key` в корне. Ошибка — файл не разбирается целиком или под `key` не список структур.
pub fn raw_list(data: &[u8], key: &str) -> Result<RawList> {
    let mut r = Reader { data, pos: 0 };
    if r.u8()? != 10 {
        bail!("NBT: корень не Compound");
    }
    let _name = r.string()?;
    let mut out = RawList::default();
    loop {
        let tag = r.u8()?;
        if tag == 0 {
            out.root_end = r.pos - 1;
            return Ok(out);
        }
        if r.string()? != key {
            r.payload(tag, 1)?;
            continue;
        }
        if tag != 9 || out.at.is_some() {
            bail!("NBT: {key} — не один список");
        }
        out.at = Some(r.pos);
        let elem = r.u8()?;
        let n = r.len(1)?;
        if elem != 10 && n > 0 {
            bail!("NBT: {key} — не список структур");
        }
        for _ in 0..n {
            let start = r.pos;
            r.payload(10, 2)?;
            out.items.push(start..r.pos);
        }
    }
}

/// Читает файл NBT размером до 32 МБ.
pub fn read_file(path: &Path) -> Result<Nbt> {
    let meta = std::fs::symlink_metadata(path)?;
    if !meta.is_file() || meta.len() > 32 << 20 {
        bail!("Недопустимый файл NBT");
    }
    parse(&std::fs::read(path)?)
}

#[cfg(test)]
pub mod tests {
    use super::*;
    use std::io::Write;

    pub fn s(out: &mut Vec<u8>, v: &str) {
        out.extend((v.len() as u16).to_be_bytes());
        out.extend(v.as_bytes());
    }
    pub fn named(out: &mut Vec<u8>, tag: u8, name: &str) {
        out.push(tag);
        s(out, name);
    }

    pub fn sample() -> Vec<u8> {
        let mut b = Vec::new();
        named(&mut b, 10, "");
        named(&mut b, 10, "Data");
        named(&mut b, 8, "LevelName");
        s(&mut b, "Мир №1");
        named(&mut b, 4, "LastPlayed");
        b.extend(1_700_000_000_000i64.to_be_bytes());
        named(&mut b, 3, "GameType");
        b.extend(1i32.to_be_bytes());
        named(&mut b, 1, "hardcore");
        b.push(1);
        named(&mut b, 9, "list");
        b.push(3);
        b.extend(2i32.to_be_bytes());
        b.extend(7i32.to_be_bytes());
        b.extend(8i32.to_be_bytes());
        named(&mut b, 11, "ints");
        b.extend(1i32.to_be_bytes());
        b.extend(5i32.to_be_bytes());
        b.push(0); // конец Data
        b.push(0); // конец корня
        b
    }

    #[test]
    fn parses_plain_and_gzip() {
        let raw = sample();
        let v = parse(&raw).unwrap();
        let d = v.get("Data").unwrap();
        assert_eq!(d.get("LevelName").unwrap().as_str(), Some("Мир №1"));
        assert_eq!(d.get("LastPlayed").unwrap().as_i64(), Some(1_700_000_000_000));
        assert_eq!(d.get("GameType").unwrap().as_i64(), Some(1));
        assert_eq!(d.get("hardcore").unwrap().as_i64(), Some(1));
        assert_eq!(d.get("list").unwrap().as_list().unwrap(), &[Nbt::Int(7), Nbt::Int(8)]);
        assert_eq!(d.get("ints").unwrap(), &Nbt::IntArray(vec![5]));
        assert!(d.get("missing").is_none());

        let mut gz = flate2::write::GzEncoder::new(Vec::new(), flate2::Compression::fast());
        gz.write_all(&raw).unwrap();
        let packed = gz.finish().unwrap();
        assert_eq!(parse(&packed).unwrap(), v);
    }

    #[test]
    fn rejects_garbage_without_panic() {
        let raw = sample();
        for n in 0..raw.len() {
            let _ = parse(&raw[..n]);
        }
        assert!(parse(&[]).is_err());
        assert!(parse(&[9, 0, 0]).is_err());
        // огромная длина массива
        let mut b = Vec::new();
        named(&mut b, 10, "");
        named(&mut b, 7, "a");
        b.extend(i32::MAX.to_be_bytes());
        assert!(parse(&b).is_err());
        // слишком глубокая вложенность
        let mut deep = Vec::new();
        named(&mut deep, 10, "");
        for _ in 0..100 {
            named(&mut deep, 10, "x");
        }
        assert!(parse(&deep).is_err());
        // неизвестный тег
        let mut bad = Vec::new();
        named(&mut bad, 10, "");
        named(&mut bad, 99, "x");
        assert!(parse(&bad).is_err());
    }
}
