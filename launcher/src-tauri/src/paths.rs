//! Раскладка папок внутри app data dir и проверки безопасности имён.

use std::path::{Path, PathBuf};

pub const DEFAULT_PROFILE: &str = "default";

#[derive(Clone, Debug)]
pub struct Paths {
    pub root: PathBuf,
}

impl Paths {
    pub fn new(root: PathBuf) -> Self {
        Self { root }
    }
    pub fn runtime_dir(&self) -> PathBuf {
        self.root.join("runtime")
    }
    pub fn java_dir(&self, major: u32) -> PathBuf {
        self.runtime_dir().join(format!("java-{major}"))
    }
    pub fn libraries_dir(&self) -> PathBuf {
        self.root.join("libraries")
    }
    pub fn assets_dir(&self) -> PathBuf {
        self.root.join("assets")
    }
    pub fn versions_dir(&self) -> PathBuf {
        self.root.join("versions")
    }
    pub fn skins_dir(&self) -> PathBuf {
        self.root.join("skins")
    }
    pub fn capes_dir(&self) -> PathBuf {
        self.root.join("capes")
    }
    pub fn cache_dir(&self) -> PathBuf {
        self.root.join("cache")
    }
    pub fn profiles_root(&self) -> PathBuf {
        self.root.join("profiles")
    }
    pub fn settings_file(&self) -> PathBuf {
        self.root.join("settings.json")
    }
    pub fn profiles_file(&self) -> PathBuf {
        self.root.join("profiles.json")
    }
    /// gameDir профиля: `default` → `<appData>/game`, остальные → `<appData>/profiles/<id>`.
    /// Возвращает `None` для небезопасного id.
    pub fn game_dir(&self, profile_id: &str) -> Option<PathBuf> {
        if !is_safe_id(profile_id) {
            return None;
        }
        Some(if profile_id == DEFAULT_PROFILE {
            self.root.join("game")
        } else {
            self.profiles_root().join(profile_id)
        })
    }
    /// Можно ли рекурсивно удалять этот путь (только внутри `<appData>`, и не сам корень).
    pub fn is_deletable_game_dir(&self, dir: &Path) -> bool {
        let game = self.root.join("game");
        dir == game || (dir.starts_with(self.profiles_root()) && dir != self.profiles_root())
    }
}

pub fn config_dir(game_dir: &Path) -> PathBuf {
    game_dir.join("config").join("phase-core")
}

/// id профиля, скина и плаща: `[a-z0-9-]{1,40}`.
pub fn is_safe_id(id: &str) -> bool {
    (1..=40).contains(&id.len())
        && id
            .bytes()
            .all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'-')
}

/// Имя файла внутри папки профиля: без разделителей, `..`, `:` и управляющих символов.
pub fn is_safe_file_name(name: &str) -> bool {
    !name.is_empty()
        && name.len() <= 200
        && !name.contains("..")
        && !name.contains(['/', '\\', ':'])
        && !name.chars().any(|c| c.is_control())
        && !name.starts_with('.')
        && name.trim() == name
}

/// Папка `<base>/<parts…>` из обычных компонентов: ни один не может быть ссылкой, junction или файлом.
/// `create` — создать недостающие; без него отсутствующая папка — `Ok(None)`.
pub fn safe_subdir(base: &Path, parts: &[&str], create: bool) -> std::io::Result<Option<PathBuf>> {
    if create {
        std::fs::create_dir_all(base)?;
    }
    let mut dir = base.to_path_buf();
    for part in parts {
        dir.push(part);
        match std::fs::symlink_metadata(&dir) {
            Ok(m) if m.file_type().is_symlink() || !m.is_dir() => {
                return Err(std::io::Error::other(format!("{} — не обычная папка", dir.display())));
            }
            Ok(_) => {}
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => {
                if !create {
                    return Ok(None);
                }
                std::fs::create_dir(&dir)?;
            }
            Err(e) => return Err(e),
        }
    }
    Ok(Some(dir))
}

/// Обычный файл внутри папки (не ссылка и не папка): размер или `None`.
pub fn regular_file_len(path: &Path) -> Option<u64> {
    let meta = std::fs::symlink_metadata(path).ok()?;
    (meta.file_type().is_file()).then(|| meta.len())
}

/// Латиница для русской буквы в нижнем регистре; `None` — не кириллица.
pub fn translit(c: char) -> Option<&'static str> {
    Some(match c {
        'а' => "a",
        'б' => "b",
        'в' => "v",
        'г' => "g",
        'д' => "d",
        'е' | 'ё' | 'э' => "e",
        'ж' => "zh",
        'з' => "z",
        'и' => "i",
        'й' => "y",
        'к' => "k",
        'л' => "l",
        'м' => "m",
        'н' => "n",
        'о' => "o",
        'п' => "p",
        'р' => "r",
        'с' => "s",
        'т' => "t",
        'у' => "u",
        'ф' => "f",
        'х' => "kh",
        'ц' => "ts",
        'ч' => "ch",
        'ш' => "sh",
        'щ' => "shch",
        'ъ' | 'ь' => "",
        'ы' => "y",
        'ю' => "yu",
        'я' => "ya",
        _ => return None,
    })
}

/// Новый id вида `<prefix>-<8 hex>` с проверкой на коллизии.
pub fn gen_id(prefix: &str, seed: &str, taken: &dyn Fn(&str) -> bool) -> String {
    let nanos = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_nanos())
        .unwrap_or(0);
    let mut n = 0u32;
    loop {
        let h = blake3::hash(format!("{seed}|{nanos}|{n}").as_bytes()).to_hex();
        let id = format!("{prefix}-{}", &h[..8]);
        if !taken(&id) {
            return id;
        }
        n += 1;
    }
}

/// Слаг из названия: латиница и цифры, иначе `fallback`. Всегда `[a-z0-9-]{1,30}`.
pub fn slugify(name: &str, fallback: &str) -> String {
    let mut out = String::new();
    let mut dash = true;
    for c in name.chars() {
        if c.is_ascii_alphanumeric() {
            out.push(c.to_ascii_lowercase());
            dash = false;
        } else if !dash {
            out.push('-');
            dash = true;
        }
    }
    let cut: String = out.chars().take(30).collect();
    let cut = cut.trim_matches('-').to_string();
    if cut.is_empty() {
        fallback.to_string()
    } else {
        cut
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ids() {
        assert!(is_safe_id("default"));
        assert!(is_safe_id("my-profile-2"));
        assert!(is_safe_id(&"a".repeat(40)));
        assert!(!is_safe_id(&"a".repeat(41)));
        assert!(!is_safe_id(""));
        assert!(!is_safe_id("../x"));
        assert!(!is_safe_id("A"));
        assert!(!is_safe_id("a_b"));
        assert!(!is_safe_id("a/b"));
        assert!(!is_safe_id("ник"));
    }

    #[test]
    fn file_names() {
        assert!(is_safe_file_name("sodium-0.6.jar"));
        assert!(is_safe_file_name("sodium-0.6.jar.disabled"));
        assert!(is_safe_file_name("Pack Name 1.21.zip"));
        assert!(!is_safe_file_name(""));
        assert!(!is_safe_file_name("../evil.jar"));
        assert!(!is_safe_file_name("a/b.jar"));
        assert!(!is_safe_file_name("a\\b.jar"));
        assert!(!is_safe_file_name("C:\\x.jar"));
        assert!(!is_safe_file_name("/etc/passwd"));
        assert!(!is_safe_file_name("a..b.jar"));
        assert!(!is_safe_file_name("a\nb.jar"));
        assert!(!is_safe_file_name(".disabled"));
        assert!(!is_safe_file_name("x.jar:stream"));
    }

    #[test]
    fn game_dirs() {
        let p = Paths::new(PathBuf::from("/data"));
        assert_eq!(p.game_dir("default").unwrap(), PathBuf::from("/data/game"));
        assert_eq!(p.game_dir("abc").unwrap(), PathBuf::from("/data/profiles/abc"));
        assert!(p.game_dir("../etc").is_none());
        assert!(p.game_dir("/abs").is_none());
        assert!(p.is_deletable_game_dir(&PathBuf::from("/data/profiles/abc")));
        assert!(p.is_deletable_game_dir(&PathBuf::from("/data/game")));
        assert!(!p.is_deletable_game_dir(&PathBuf::from("/data")));
        assert!(!p.is_deletable_game_dir(&PathBuf::from("/data/profiles")));
        assert!(!p.is_deletable_game_dir(&PathBuf::from("/etc")));
    }

    #[test]
    fn safe_subdirs() {
        let d = crate::util::TempDir::new("subdir");
        let base = d.path().join("game");
        assert!(safe_subdir(&base, &["config", "phase-core"], false).unwrap().is_none());
        let made = safe_subdir(&base, &["config", "phase-core", "configs"], true).unwrap().unwrap();
        assert!(made.is_dir() && made.ends_with("config/phase-core/configs"));
        // файл на месте папки — отказ
        std::fs::write(base.join("config/phase-core/sounds"), b"x").unwrap();
        assert!(safe_subdir(&base, &["config", "phase-core", "sounds", "hit"], true).is_err());
        // ссылка на чужую папку — отказ (если ОС разрешает создать ссылку)
        let outside = d.path().join("outside");
        std::fs::create_dir_all(&outside).unwrap();
        let link = base.join("config/phase-core/linked");
        #[cfg(windows)]
        let made_link = std::os::windows::fs::symlink_dir(&outside, &link).is_ok();
        #[cfg(unix)]
        let made_link = std::os::unix::fs::symlink(&outside, &link).is_ok();
        if made_link {
            assert!(safe_subdir(&base, &["config", "phase-core", "linked"], false).is_err());
            assert!(safe_subdir(&base, &["config", "phase-core", "linked", "x"], true).is_err());
            assert!(!outside.join("x").exists());
        }
        assert_eq!(regular_file_len(&base.join("config/phase-core/sounds")), Some(1));
        assert_eq!(regular_file_len(&made), None);
        assert_eq!(regular_file_len(&base.join("nope")), None);
    }

    #[test]
    fn translit_letters() {
        let s: String = "вечер щука".chars().map(|c| translit(c).unwrap_or(" ")).collect();
        assert_eq!(s, "vecher shchuka");
        assert_eq!(translit('q'), None);
    }

    #[test]
    fn slugs_and_generated_ids() {
        assert_eq!(slugify("My Profile!", "p"), "my-profile");
        assert_eq!(slugify("Привет", "profile"), "profile");
        assert!(is_safe_id(&slugify(&"x".repeat(100), "p")));
        let id = gen_id("skin", "Notch", &|_| false);
        assert!(is_safe_id(&id) && id.starts_with("skin-"));
        let a = gen_id("s", "x", &|_| false);
        assert!(is_safe_id(&a));
    }
}
