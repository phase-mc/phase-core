# Phase Core

Клиент Minecraft на Fabric: лаунчер для Windows запускает любую версию от 1.16.5, внутриигровой мод — для 1.20.1, 1.21, 1.21.1, 1.21.4–1.21.8, 1.21.10, 1.21.11 и всех от 26.1 до 26.4.1.
Бесплатно, без подписки и магазина, код открыт под GPL-3.0.

Сайт: https://core.phase.yeskendir.com · Скачать: [Releases](https://github.com/phase-mc/phase-core/releases)

![Игрок в шляпе Phase и плаще с луной на вишнёвом холме, кадр из Phase Core с шейдерами](site/assets/img/hero-1920.webp)

| Пульт на Right Shift | Лаунчер, экран «Играть» |
| --- | --- |
| ![Пульт Phase Core, категория «Персонаж»](site/assets/img/pult-960.webp) | ![Лаунчер Phase Core, экран «Играть»](site/assets/img/launcher-ru-960.webp) |
| **Бой: метка цели и карточка противника** | **Пауза листом** |
| ![Метка цели и карточка противника с HUD Phase Core](site/assets/img/combat-960.webp) | ![Пауза Phase Core: лист с миром и плитки разделов](site/assets/img/pause-960.webp) |

## Что внутри

- **Лаунчер** (`launcher/`, Tauri 2, Svelte 5, Rust) сам ставит нужную Java, Minecraft от 1.16.5 до
  последней версии, Fabric и моды ускорения совместимой связкой. Разделы: «Играть» (последний мир одной кнопкой), «Моды» (установленное, наборы под одним переключателем и поиск на
  Modrinth), «Профили» (сборки, смена версии, разбор краша и поиск виновного мода, миры (копии, перенос в другой профиль, имя, `.zip`), список серверов, снимки и клипы, вертикальная копия клипа для Shorts и TikTok,
  импорт и экспорт `.mrpack`), «Гардероб», «Сеть» (Phase LAN: комната, приглашения, вход в мир друга) и
  «Настройки». Для игры нужен вход Microsoft с лицензией Minecraft: Java Edition (подходит и Xbox Game Pass для ПК):
  он идёт на странице Microsoft в браузере, пароль лаунчер не видит. Без входа лаунчер открывается, но игру не запускает.
  Если лицензию подтверждали не больше 30 дней назад, одиночная игра работает и без интернета.
- **Мод** (`mod/`, Fabric, 1.20.1, 1.21, 1.21.1, 1.21.4–1.21.8, 1.21.10, 1.21.11 и от 26.1 до 26.4.1): лобби, Пульт по Right Shift, HUD в трёх стилях и Островок,
  редакторы HUD и рук, визуалы боя и мира, облик из гардероба, метки мест и место смерти, поиск по инвентарю и чату, время и повторы в чате, клипы последних секунд игры по клавише, приглашение друга из меню паузы через Phase LAN. Русский и английский.
- **Сайт** (`site/`): статические страницы на GitHub Pages.

Как лаунчер и мод договариваются (файлы `launcher-sync.json`, `skin.json`, API лаунчера) — в
[`docs/contract.md`](docs/contract.md). Замеры FPS с визуалами и шейдерами — в
[`docs/checks/v0.4-live.md`](docs/checks/v0.4-live.md), проверка последней версии в игре — в [`docs/checks/v0.12-live.md`](docs/checks/v0.12-live.md).

## Сеть и данные

Лаунчер ходит только на хосты из списка `ALLOWED_HOSTS` в `launcher/src-tauri/src/net.rs`, остальные он
отклоняет:

- Mojang и Minecraft: `piston-meta.mojang.com`, `launchermeta.mojang.com`, `piston-data.mojang.com`,
  `libraries.minecraft.net`, `resources.download.minecraft.net`, а для скина по нику — `api.mojang.com`,
  `sessionserver.mojang.com`, `textures.minecraft.net`;
- Fabric: `meta.fabricmc.net`, `maven.fabricmc.net`;
- Modrinth: `api.modrinth.com`, `cdn.modrinth.com`;
- Adoptium (Java 8, 17, 21 и новее): `api.adoptium.net`;
- GitHub (файлы релизов Adoptium, Phase Companion и самого лаунчера): `github.com`, `objects.githubusercontent.com`,
  `release-assets.githubusercontent.com`, `github-releases.githubusercontent.com`;
- вход Microsoft и проверка лицензии: `login.microsoftonline.com`, `user.auth.xboxlive.com`,
  `xsts.auth.xboxlive.com`, `api.minecraftservices.com`.

Кроме них лаунчер спрашивает онлайн и задержку у серверов из вашего списка в игре, пока открыт экран «Играть» или список серверов профиля. Это тот же
запрос, который шлёт сама игра в окне «Сетевая игра».

Телеметрии нет, своих серверов и аккаунтов нет.

## Сборка из исходников

Нужны Node.js 22+, Rust (stable) и JDK 25+: Gradle с Fabric Loom 1.19 запускается на Java 25 и новее, а сам мод собирается под Java 17, 21 или 25, смотря для какой версии игры.

```powershell
# мод: jar в mod/build/libs/ (Linux и macOS: ./gradlew build)
cd mod
.\gradlew.bat build

# лаунчер: проверки и установщик с модом внутри в launcher/src-tauri/target/release/bundle/nsis/
cd ..\launcher
npm ci
npm run check
npm test
npm run release
```

`npm run release` берёт из `mod/build/libs/` файлы мода той версии, что указана в `mod/gradle.properties`, и кладёт их в установщик рядом с лаунчером: установленный лаунчер ставит мод в профили, для чьей версии Minecraft он собран. Без собранного мода команда остановится с подсказкой.

`npm run tauri dev` запускает лаунчер в режиме разработки. Rust-тесты: `cargo test` в `launcher/src-tauri`.

## Официальные сборки

Релизы собирает GitHub Actions из этого репозитория (`.github/workflows/release.yml`), рядом с файлами лежит
`SHA256SUMS.txt`. Проверить скачанный установщик:

```powershell
Get-FileHash ".\Phase.Core_*_x64-setup.exe" -Algorithm SHA256
```

## Лицензия

Код — GNU GPL v3.0 only, см. [`LICENSE`](LICENSE). Название «Phase Core», знак луны и маскоты — не часть
лицензии: форк выходит под своим именем и значком, подробности в [`NOTICE.md`](NOTICE.md).

Phase Core — неофициальный продукт для Minecraft, не связан с Mojang и Microsoft.

---

## English

![The Phase Core launcher, Play screen](site/assets/img/launcher-en-960.webp)

Phase Core is a Minecraft client on Fabric: a Windows launcher (Tauri 2, Svelte 5, Rust) that installs the right
Java, any Minecraft from 1.16.5 to the latest, Fabric and a compatible set of performance mods, backs up worlds
and finds the mod that breaks the game, plus an in-game mod for 1.20.1, 1.21, 1.21.1, 1.21.4–1.21.8, 1.21.10, 1.21.11 and every version from 26.1 to 26.4.1 with a lobby, a control panel on Right
Shift, HUD styles, combat and world visuals and a wardrobe. To play you sign in with a Microsoft account that has
Minecraft: Java Edition (Xbox Game Pass for PC works too); you do it on Microsoft's page in the browser, and the
launcher never sees your password. If the licence was confirmed within the last 30 days, singleplayer also works
without the internet. Free, no telemetry, code under GPL-3.0-only. The
name, the moon mark and the mascots are not licensed for forks (see `NOTICE.md`). Build steps are above;
official builds come from GitHub Actions with `SHA256SUMS.txt`. Not an official Minecraft product, not
approved by or associated with Mojang or Microsoft.
