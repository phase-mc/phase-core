//! Добровольная поддержка: кнопка «Пожертвовать» открывает страницу нашего сайта в браузере.

use crate::settings::Language;

/// Выключатель кнопки: `true`, когда страница поддержки на сайте работает. Пока `false`, кнопки нет.
pub const SUPPORT_READY: bool = false;

pub fn url(lang: Language) -> &'static str {
    match lang {
        Language::Ru => "https://core.phase.yeskendir.com/support/",
        Language::En => "https://core.phase.yeskendir.com/en/support/",
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn page_follows_the_language_and_stays_on_our_site() {
        assert_ne!(url(Language::Ru), url(Language::En));
        for lang in [Language::Ru, Language::En] {
            assert_eq!(crate::net::host_of(url(lang)), "core.phase.yeskendir.com");
            assert!(url(lang).starts_with("https://") && url(lang).ends_with("/support/"));
        }
    }
}
