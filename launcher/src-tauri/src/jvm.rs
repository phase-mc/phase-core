//! Аргументы JVM (Java 8–25) и функции игры, зависящие от настроек.

use crate::mc::Features;
use crate::settings::GcMode;

const COMMON: &[&str] = &[
    "-Dstdout.encoding=UTF-8",
    "-Dstderr.encoding=UTF-8",
    "-XX:+DisableExplicitGC",
    "-XX:+PerfDisableSharedMem",
];

const G1: &[&str] = &[
    "-XX:+UseG1GC",
    "-XX:+ParallelRefProcEnabled",
    "-XX:MaxGCPauseMillis=50",
    "-XX:+UnlockExperimentalVMOptions",
    "-XX:G1NewSizePercent=30",
    "-XX:G1MaxNewSizePercent=40",
    "-XX:G1HeapRegionSize=8M",
    "-XX:G1ReservePercent=20",
    "-XX:G1HeapWastePercent=5",
    "-XX:G1MixedGCCountTarget=4",
    "-XX:InitiatingHeapOccupancyPercent=15",
    "-XX:G1MixedGCLiveThresholdPercent=90",
    "-XX:G1RSetUpdatingPauseTimePercent=5",
    "-XX:SurvivorRatio=32",
    "-XX:MaxTenuringThreshold=1",
];

const ZGC: &str = "-XX:+UseZGC";
/// Поколенческий ZGC включается ключом только в Java 21–22: раньше ключа нет и JVM не стартует,
/// с 23 он по умолчанию, а сам ключ объявлен устаревшим.
const ZGC_GENERATIONAL: &str = "-XX:+ZGenerational";

/// Java 25 на Windows теряет охранную страницу стека, и поток, которому нужно ещё немного стека, закрывает игру
/// без отчёта (`0xC0000005` в `jvm.dll`, JDK-8394484). С этим ключом стек занимается сразу и расти ему не нужно.
/// Только для 25: ключ служебный, другая Java может его не знать и не запуститься.
const PRETOUCH_STACKS: &[&str] = &["-XX:+UnlockDiagnosticVMOptions", "-XX:+AlwaysPreTouchStacks"];

/// ZGC без экспериментального режима есть с Java 15; на более старой берётся G1.
pub fn supports_zgc(java: u32) -> bool {
    java >= 15
}

/// Разбор строки пользовательских аргументов: пробелы разделяют, кавычки группируют.
pub fn split_args(s: &str) -> Vec<String> {
    let mut out = Vec::new();
    let mut cur = String::new();
    let mut quote: Option<char> = None;
    let mut started = false;
    for c in s.chars() {
        match (quote, c) {
            (Some(q), c) if c == q => quote = None,
            (Some(_), c) => cur.push(c),
            (None, '"' | '\'') => {
                quote = Some(c);
                started = true;
            }
            (None, c) if c.is_whitespace() => {
                if started || !cur.is_empty() {
                    out.push(std::mem::take(&mut cur));
                    started = false;
                }
            }
            (None, c) => cur.push(c),
        }
    }
    if started || !cur.is_empty() {
        out.push(cur);
    }
    out
}

/// `-Xmx/-Xms`, общие флаги, сборщик мусора, затем пользовательские аргументы.
pub fn jvm_args(java: u32, ram_mb: u32, gc: GcMode, extra: &str) -> Vec<String> {
    let mut v = vec![format!("-Xmx{ram_mb}M"), format!("-Xms{ram_mb}M")];
    v.extend(COMMON.iter().map(|s| s.to_string()));
    // До Java 19 вывод идёт в кодировке системы (cp1251): задаём UTF-8 так, как она понимает.
    if java < 19 {
        v.push("-Dfile.encoding=UTF-8".into());
    }
    if gc == GcMode::Zgc && supports_zgc(java) {
        v.push(ZGC.into());
        if (21..=22).contains(&java) {
            v.push(ZGC_GENERATIONAL.into());
        }
    } else {
        v.extend(G1.iter().map(|s| s.to_string()));
    }
    if java == 25 {
        v.extend(PRETOUCH_STACKS.iter().map(|s| s.to_string()));
    }
    v.extend(split_args(extra));
    v
}

/// Фичи шаблона запуска. `has_custom_resolution` включается, когда размер окна задан.
pub fn game_features(resolution: Option<(u32, u32)>) -> Features {
    let mut f: Features = [
        "is_demo_user",
        "has_custom_resolution",
        "has_quick_plays_support",
        "is_quick_play_singleplayer",
        "is_quick_play_multiplayer",
        "is_quick_play_realms",
    ]
    .iter()
    .map(|k| (k.to_string(), false))
    .collect();
    if resolution.is_some() {
        f.insert("has_custom_resolution".into(), true);
    }
    f
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn g1_flags_and_order() {
        let a = jvm_args(21, 4096, GcMode::G1, "");
        assert_eq!(a[0], "-Xmx4096M");
        assert_eq!(a[1], "-Xms4096M");
        for flag in [
            "-Dstdout.encoding=UTF-8",
            "-Dstderr.encoding=UTF-8",
            "-XX:+DisableExplicitGC",
            "-XX:+PerfDisableSharedMem",
            "-XX:+UseG1GC",
            "-XX:MaxGCPauseMillis=50",
            "-XX:G1HeapRegionSize=8M",
            "-XX:InitiatingHeapOccupancyPercent=15",
            "-XX:MaxTenuringThreshold=1",
        ] {
            assert!(a.contains(&flag.to_string()), "{flag}");
        }
        assert!(!a.iter().any(|f| f.contains("ZGC")));
        assert_eq!(a.len(), 2 + COMMON.len() + G1.len());
        let unlock = a.iter().position(|f| f == "-XX:+UnlockExperimentalVMOptions").unwrap();
        let region = a.iter().position(|f| f == "-XX:G1NewSizePercent=30").unwrap();
        assert!(unlock < region);
    }

    #[test]
    fn zgc_and_extra_args() {
        let a = jvm_args(21, 6144, GcMode::Zgc, "-XX:+UseStringDeduplication  -Dfoo=\"a b\" 'x y'");
        assert!(a.contains(&"-XX:+UseZGC".to_string()));
        assert!(a.contains(&"-XX:+ZGenerational".to_string()));
        assert!(!a.iter().any(|f| f.contains("G1")));
        assert_eq!(a[0], "-Xmx6144M");
        let n = a.len();
        assert_eq!(a[n - 3], "-XX:+UseStringDeduplication");
        assert_eq!(a[n - 2], "-Dfoo=a b");
        assert_eq!(a[n - 1], "x y");
        assert_eq!(jvm_args(21, 2048, GcMode::G1, "   ").len(), 2 + COMMON.len() + G1.len());
    }

    #[test]
    fn flags_fit_every_java() {
        let zgc = |java| jvm_args(java, 4096, GcMode::Zgc, "");
        let has = |a: &[String], f: &str| a.iter().any(|x| x == f);
        assert!(has(&zgc(8), "-XX:+UseG1GC") && !has(&zgc(8), ZGC));
        for java in [16, 17, 23, 25] {
            let a = zgc(java);
            assert!(has(&a, ZGC) && !has(&a, ZGC_GENERATIONAL), "{java}");
        }
        assert!(has(&zgc(21), ZGC_GENERATIONAL));
        for java in [8, 16, 17] {
            assert!(has(&jvm_args(java, 4096, GcMode::G1, ""), "-Dfile.encoding=UTF-8"), "{java}");
        }
        for java in [21, 25] {
            assert!(!has(&jvm_args(java, 4096, GcMode::G1, ""), "-Dfile.encoding=UTF-8"), "{java}");
        }
    }

    #[test]
    fn java_25_touches_stacks_and_a_player_can_turn_it_off() {
        for java in [8, 17, 21, 24, 26] {
            assert!(!jvm_args(java, 4096, GcMode::G1, "").iter().any(|f| PRETOUCH_STACKS.contains(&f.as_str())), "{java}");
        }
        let a = jvm_args(25, 4096, GcMode::Zgc, "-XX:-AlwaysPreTouchStacks");
        let at = |f: &str| a.iter().position(|x| x == f).unwrap();
        // служебные ключи открываются раньше самого ключа, а слово игрока — последнее
        assert!(at(PRETOUCH_STACKS[0]) < at(PRETOUCH_STACKS[1]) && at(PRETOUCH_STACKS[1]) < at("-XX:-AlwaysPreTouchStacks"));
    }

    #[test]
    fn resolution_feature() {
        assert!(!game_features(None)["has_custom_resolution"]);
        assert!(game_features(Some((1280, 720)))["has_custom_resolution"]);
        assert_eq!(game_features(None).len(), 6);
    }
}
