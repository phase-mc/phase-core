//! Ошибки API: `{ code, message }` для фронтенда.

use serde::Serialize;
use std::fmt;

#[derive(Serialize, Clone, Copy, Debug, PartialEq, Eq)]
#[serde(rename_all = "snake_case")]
pub enum ErrorCode {
    InvalidNick,
    NickNotFound,
    Network,
    Io,
    InvalidImage,
    InvalidInput,
    NotFound,
    Busy,
    LastProfile,
    GameRunning,
    Java,
    Launch,
    /// Fabric не запустит моды профиля: нет библиотеки, не та версия, конфликт.
    ModsBroken,
    /// Вход Microsoft: отменён, устарел или не удался — и причины, понятные игроку.
    AuthCancelled,
    AuthExpired,
    AuthFailed,
    AuthNoGame,
    AuthNoXbox,
    AuthAge,
    AuthRegion,
    /// Игрок не закончил вход в браузере за отведённое время.
    AuthTimeout,
    /// Игра куплена, но ник в Minecraft ещё не создан.
    AuthNoProfile,
    /// Связи нет, а лицензию давно не подтверждали.
    AuthRecheck,
    /// Нет ни одного аккаунта.
    NoAccount,
    /// Mojang не одобрила приложение: сервис Minecraft отвечает 403 на любой вход из него.
    AuthNotApproved,
    /// Обновление лаунчера не подписано нашим ключом.
    UpdateRejected,
    Unknown,
}

#[derive(Serialize, Clone, Debug, PartialEq)]
pub struct ApiError {
    pub code: ErrorCode,
    pub message: String,
}

pub type ApiResult<T> = Result<T, ApiError>;

impl ApiError {
    pub fn new(code: ErrorCode, message: impl Into<String>) -> Self {
        Self {
            code,
            message: message.into(),
        }
    }
    pub fn invalid_input(message: impl Into<String>) -> Self {
        Self::new(ErrorCode::InvalidInput, message)
    }
    pub fn not_found(message: impl Into<String>) -> Self {
        Self::new(ErrorCode::NotFound, message)
    }
    pub fn network(message: impl Into<String>) -> Self {
        Self::new(ErrorCode::Network, message)
    }
    pub fn invalid_image(message: impl Into<String>) -> Self {
        Self::new(ErrorCode::InvalidImage, message)
    }
    pub fn busy(message: impl Into<String>) -> Self {
        Self::new(ErrorCode::Busy, message)
    }
}

impl fmt::Display for ApiError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(&self.message)
    }
}

impl std::error::Error for ApiError {}

impl From<anyhow::Error> for ApiError {
    fn from(e: anyhow::Error) -> Self {
        // Код берётся у первой ApiError в цепочке; текст — вся цепочка.
        let text = format!("{e:#}");
        for cause in e.chain() {
            if let Some(api) = cause.downcast_ref::<ApiError>() {
                return Self::new(api.code, text);
            }
            if cause.downcast_ref::<std::io::Error>().is_some() {
                return Self::new(ErrorCode::Io, text);
            }
        }
        Self::new(ErrorCode::Unknown, text)
    }
}

impl From<std::io::Error> for ApiError {
    fn from(e: std::io::Error) -> Self {
        Self::new(ErrorCode::Io, e.to_string())
    }
}

/// Присваивает код ошибке anyhow, сохраняя исходный текст.
pub trait WithCode<T> {
    fn code(self, code: ErrorCode) -> anyhow::Result<T>;
    /// Присваивает код, только если у ошибки его ещё нет.
    fn default_code(self, code: ErrorCode) -> anyhow::Result<T>;
}

impl<T> WithCode<T> for anyhow::Result<T> {
    fn code(self, code: ErrorCode) -> anyhow::Result<T> {
        self.map_err(|e| anyhow::Error::new(ApiError::new(code, format!("{e:#}"))))
    }
    fn default_code(self, code: ErrorCode) -> anyhow::Result<T> {
        self.map_err(|e| {
            if e.chain().any(|c| c.downcast_ref::<ApiError>().is_some()) {
                e
            } else {
                anyhow::Error::new(ApiError::new(code, format!("{e:#}")))
            }
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn codes_serialize_snake_case() {
        let v = serde_json::to_value(ApiError::new(ErrorCode::LastProfile, "x")).unwrap();
        assert_eq!(v["code"], "last_profile");
        assert_eq!(v["message"], "x");
        let n = serde_json::to_value(ApiError::new(ErrorCode::NickNotFound, "")).unwrap();
        assert_eq!(n["code"], "nick_not_found");
        let a = serde_json::to_value([
            ErrorCode::AuthTimeout,
            ErrorCode::AuthNotApproved,
            ErrorCode::AuthNoProfile,
            ErrorCode::AuthRecheck,
            ErrorCode::NoAccount,
        ])
        .unwrap();
        assert_eq!(a, serde_json::json!(["auth_timeout", "auth_not_approved", "auth_no_profile", "auth_recheck", "no_account"]));
    }

    #[test]
    fn anyhow_keeps_code() {
        let e: anyhow::Error = anyhow::Error::new(ApiError::network("нет сети")).context("внешний");
        let api = ApiError::from(e);
        assert_eq!(api.code, ErrorCode::Network);
        assert!(api.message.contains("внешний"));
        let io: anyhow::Error = std::io::Error::other("x").into();
        assert_eq!(ApiError::from(io).code, ErrorCode::Io);
        assert_eq!(ApiError::from(anyhow::anyhow!("a")).code, ErrorCode::Unknown);
    }
}
