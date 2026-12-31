//! Страница проекта Modrinth в каталоге: описание, снимки и версии под игру профиля.

use crate::content::{self, CatalogKind, ContentKind, MrVersion, API};
use crate::error::{ApiError, ApiResult};
use crate::net;
use serde::{Deserialize, Serialize};
use std::collections::HashSet;

/// Описания бывают огромными: показываем начало.
const MAX_BODY: usize = 60_000;
const MAX_SHOTS: usize = 24;
const MAX_VERSIONS: usize = 60;
const CDN: &str = "https://cdn.modrinth.com/";

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ProjectShot {
    pub url: String,
    pub title: Option<String>,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ProjectVersion {
    pub id: String,
    pub number: String,
    /// `release` | `beta` | `alpha`.
    pub channel: String,
    /// ISO 8601.
    pub published: String,
    pub size_bytes: Option<u64>,
    pub installed: bool,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ProjectPage {
    /// Разметка Markdown как есть: интерфейс показывает из неё только текст.
    pub body: String,
    pub shots: Vec<ProjectShot>,
    pub license: Option<String>,
    pub updated: Option<String>,
    /// Подходящие профилю, первая — та, что ставится обычной кнопкой.
    pub versions: Vec<ProjectVersion>,
}

#[derive(Deserialize)]
struct Raw {
    #[serde(default)]
    body: String,
    #[serde(default)]
    updated: Option<String>,
    #[serde(default)]
    license: Option<RawLicense>,
    #[serde(default)]
    gallery: Vec<RawShot>,
}

#[derive(Deserialize)]
struct RawLicense {
    #[serde(default)]
    id: String,
    #[serde(default)]
    name: String,
}

#[derive(Deserialize)]
struct RawShot {
    url: String,
    #[serde(default)]
    title: Option<String>,
    #[serde(default)]
    featured: bool,
    #[serde(default)]
    ordering: i64,
}

fn clip(mut s: String, max: usize) -> String {
    if s.len() > max {
        let mut end = max;
        while !s.is_char_boundary(end) {
            end -= 1;
        }
        s.truncate(end);
    }
    s
}

/// `installed` — имена файлов проекта, которые уже лежат в профиле.
fn build(raw: Raw, versions: &[MrVersion], kind: CatalogKind, mc: &str, installed: &HashSet<String>) -> ProjectPage {
    let suitable = match kind.content() {
        Some(k) => content::suitable_versions(versions, k, mc),
        None => content::suitable_versions_for(versions, &["fabric"], ".mrpack", mc),
    };
    let mut shots = raw.gallery;
    shots.retain(|s| s.url.starts_with(CDN));
    shots.sort_by_key(|s| (!s.featured, s.ordering));
    ProjectPage {
        body: clip(raw.body, MAX_BODY),
        shots: shots
            .into_iter()
            .take(MAX_SHOTS)
            .map(|s| ProjectShot { url: s.url, title: s.title.filter(|t| !t.trim().is_empty()) })
            .collect(),
        license: raw
            .license
            .map(|l| if l.name.is_empty() { l.id } else { l.name })
            .filter(|l| !l.is_empty() && !l.starts_with("LicenseRef")),
        updated: raw.updated,
        versions: suitable
            .into_iter()
            .take(MAX_VERSIONS)
            .map(|(v, f)| ProjectVersion {
                id: v.id.clone(),
                number: v.version_number.clone(),
                channel: v.version_type.clone(),
                published: v.date_published.clone(),
                size_bytes: f.size,
                installed: installed.contains(&f.filename),
            })
            .collect(),
    }
}

pub async fn load(
    client: &reqwest::Client,
    project_id: &str,
    kind: CatalogKind,
    mc: &str,
    game_dir: &std::path::Path,
) -> ApiResult<ProjectPage> {
    if !content::is_modrinth_id(project_id) {
        return Err(ApiError::invalid_input("Некорректный id проекта"));
    }
    let loaders: &[&str] = kind.content().map_or(&["fabric"], |k: ContentKind| k.loaders());
    let project_url = format!("{API}/project/{project_id}");
    let (raw, versions) = tokio::try_join!(
        net::get_json::<Raw>(client, &project_url),
        content::fetch_versions_for(client, project_id, loaders, mc),
    )?;
    let installed = kind
        .content()
        .map(|k| content::project_files(game_dir, k, project_id).into_iter().collect())
        .unwrap_or_default();
    Ok(build(raw, &versions, kind, mc, &installed))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn raw() -> Raw {
        serde_json::from_value(serde_json::json!({
            "body": "# Мод", "updated": "2026-01-02T03:04:05Z",
            "license": {"id": "MIT", "name": "MIT License"},
            "gallery": [
                {"url": "https://cdn.modrinth.com/data/a/2.png", "title": " ", "ordering": 2},
                {"url": "https://example.com/x.png"},
                {"url": "https://cdn.modrinth.com/data/a/1.png", "title": "Вид", "ordering": 1},
                {"url": "https://cdn.modrinth.com/data/a/f.png", "featured": true, "ordering": 9}
            ]
        }))
        .unwrap()
    }

    fn versions() -> Vec<MrVersion> {
        let v = |id: &str, kind: &str, date: &str, game: &str| {
            serde_json::json!({"id": id, "version_number": id, "version_type": kind, "date_published": date,
                "game_versions": [game], "loaders": ["fabric"], "files": [{"url": "u", "filename": format!("{id}.jar"), "primary": true, "size": 7}]})
        };
        serde_json::from_value(serde_json::json!([
            v("beta", "beta", "2026-03-01", "1.21.1"),
            v("old", "release", "2026-01-01", "1.21.1"),
            v("new", "release", "2026-02-01", "1.21.1"),
            v("other", "release", "2026-04-01", "1.20.1")
        ]))
        .unwrap()
    }

    #[test]
    fn a_page_lists_only_suitable_versions_and_marks_the_installed_one() {
        let p = build(raw(), &versions(), CatalogKind::Mod, "1.21.1", &HashSet::from(["old.jar".to_string()]));
        let ids: Vec<_> = p.versions.iter().map(|v| (v.id.as_str(), v.installed, v.size_bytes)).collect();
        assert_eq!(ids, [("new", false, Some(7)), ("old", true, Some(7)), ("beta", false, Some(7))]);
        assert_eq!(p.license.as_deref(), Some("MIT License"));
    }

    #[test]
    fn shots_come_only_from_the_modrinth_cdn_with_the_featured_one_first() {
        let p = build(raw(), &[], CatalogKind::Mod, "1.21.1", &HashSet::new());
        let urls: Vec<_> = p.shots.iter().map(|s| s.url.rsplit('/').next().unwrap()).collect();
        assert_eq!(urls, ["f.png", "1.png", "2.png"]);
        assert_eq!((p.shots[1].title.as_deref(), p.shots[2].title.as_deref()), (Some("Вид"), None));
    }

    #[test]
    fn a_long_body_is_cut_between_letters() {
        assert_eq!(clip("яяя".into(), 3), "я");
        assert_eq!(clip("abc".into(), 3), "abc");
    }
}
