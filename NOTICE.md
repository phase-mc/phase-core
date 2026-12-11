# Phase Core: лицензия, название и знак

## Код

Код лаунчера (`launcher/`), мода (`mod/`) и страниц сайта (`site/`) распространяется по лицензии
GNU General Public License v3.0 only (`LICENSE`). Пользоваться, изучать, менять и распространять его можно.
Если вы распространяете изменённую версию или программу на этом коде, её исходники тоже открываются под
GPL-3.0, с сохранением авторских уведомлений и этого файла.

## Название и знак

«Phase Core», знак луны «Терминатор» и маскоты Phase — опознавательные знаки проекта. Пользуясь
пунктом 7(e) GPL-3.0, проект не даёт прав на них по праву на товарные знаки:

- форк или своя сборка выходит под другим названием и со своим значком;
- нельзя выдавать свою сборку за Phase Core или за его официальную версию;
- можно писать «основано на Phase Core» со ссылкой на https://github.com/phase-mc/phase-core.

Официальные сборки публикуются только в Releases репозитория `phase-mc/phase-core` и собираются
GitHub Actions из этого кода; рядом лежит `SHA256SUMS.txt`.

## Чужие компоненты

- Шрифты — SIL Open Font License 1.1: Inter в моде (`mod/src/main/resources/assets/phase-core/font/inter/`, рядом
  `ofl.txt`); Onest, Unbounded и JetBrains Mono на сайте (`site/assets/fonts/`, рядом тексты OFL) и в лаунчере
  (пакеты npm `@fontsource`, лицензии внутри пакетов).
- Зависимости npm, Cargo и Gradle — под своими лицензиями, их список в `launcher/package-lock.json`,
  `launcher/src-tauri/Cargo.lock` и `mod/build.gradle`.
- Java, Minecraft, Fabric и моды ядра (Sodium и другие) лаунчер скачивает на компьютер игрока из
  официальных источников (Adoptium, Mojang, Fabric, Modrinth); в репозиторий и сборки они не входят.

NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.
Phase Core — неофициальный продукт для Minecraft, не связан с Mojang и Microsoft.

---

# Phase Core: licence, name and mark

The launcher, mod and site code is licensed under GPL-3.0-only (`LICENSE`). Under section 7(e) of
GPL-3.0, no rights are granted under trademark law to the name "Phase Core", the Terminator moon mark or the
Phase mascots: a fork ships under its own name and icon and must not present itself as Phase Core.
"Based on Phase Core" with a link to this repository is welcome. Official builds are published only in this
repository's Releases, built by GitHub Actions from this code, with `SHA256SUMS.txt`.
