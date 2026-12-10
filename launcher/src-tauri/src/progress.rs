//! Прогресс: события `install://progress` и `content://progress`.

use serde::Serialize;
use tauri::{AppHandle, Emitter};

pub const INSTALL_EVENT: &str = "install://progress";
pub const CONTENT_EVENT: &str = "content://progress";
pub const PACK_EVENT: &str = "pack://progress";

#[derive(Serialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct InstallProgress {
    pub profile_id: String,
    pub stage: String,
    pub current: u64,
    pub total: u64,
    pub detail: Option<String>,
}

#[derive(Serialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct ContentProgress {
    pub profile_id: String,
    pub project_id: String,
    pub stage: String,
    pub current: u64,
    pub total: u64,
    pub message: Option<String>,
}

/// Прогресс импорта модпака: `stage` = `read` | `download` | `overrides` | `done`.
#[derive(Serialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct PackProgress {
    pub stage: String,
    pub current: u64,
    pub total: u64,
    pub detail: Option<String>,
}

pub trait PackSink: Send + Sync {
    fn emit(&self, ev: PackProgress);
}

pub struct TauriPackSink(pub AppHandle);

impl PackSink for TauriPackSink {
    fn emit(&self, ev: PackProgress) {
        let _ = self.0.emit(PACK_EVENT, ev);
    }
}

/// Отчёт об этапах установки. Пустой `detail` превращается в `null`.
pub trait Reporter: Send + Sync {
    fn report(&self, stage: &str, current: u64, total: u64, detail: &str);
}

pub struct TauriReporter {
    pub app: AppHandle,
    pub profile_id: String,
}

impl Reporter for TauriReporter {
    fn report(&self, stage: &str, current: u64, total: u64, detail: &str) {
        let _ = self.app.emit(
            INSTALL_EVENT,
            InstallProgress {
                profile_id: self.profile_id.clone(),
                stage: stage.to_string(),
                current,
                total,
                detail: (!detail.is_empty()).then(|| detail.to_string()),
            },
        );
    }
}

/// Получатель событий установки контента.
pub trait ContentSink: Send + Sync {
    fn emit(&self, ev: ContentProgress);
}

pub struct TauriContentSink(pub AppHandle);

impl ContentSink for TauriContentSink {
    fn emit(&self, ev: ContentProgress) {
        let _ = self.0.emit(CONTENT_EVENT, ev);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn event_shapes_are_camel_case() {
        let v = serde_json::to_value(InstallProgress {
            profile_id: "default".into(),
            stage: "mods".into(),
            current: 1,
            total: 2,
            detail: None,
        })
        .unwrap();
        assert_eq!(v["profileId"], "default");
        assert!(v["detail"].is_null());
        let c = serde_json::to_value(ContentProgress {
            profile_id: "p".into(),
            project_id: "x".into(),
            stage: "done".into(),
            current: 0,
            total: 0,
            message: Some("ok".into()),
        })
        .unwrap();
        assert_eq!(c["projectId"], "x");
        assert_eq!(c["message"], "ok");
    }
}
