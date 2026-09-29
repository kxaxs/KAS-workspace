# Project Rules — android gui workspace

## APK Output Location

All built APK files (debug and release) must always be copied to:

```
C:\Users\kas\Desktop\android gui\downloads\
```

Create this directory automatically if it doesn't exist. This applies to ALL projects in this workspace (KAS-buh, KAS-pulse, KAS-aktive, etc.).

Naming convention: `<project-name>-debug.apk` or `<project-name>-release.apk`

## Изоляция проектов (git)

Каждый проект в `artifacts/` — НЕЗАВИСИМЫЙ git-репозиторий со своей историей:

- `artifacts/KAS-aktive/.git`
- `artifacts/KAS-buh/.git`
- `artifacts/KAS-pulse/.git`

Обязательные правила для всех сессий:

1. Коммиты по проекту делаются ТОЛЬКО внутри репозитория этого проекта
   (workdir = `artifacts/<проект>` или `git -C artifacts/<проект> ...`).
2. Корневой репозиторий `android gui` проекты больше не отслеживает:
   `artifacts/KAS-aktive/`, `artifacts/KAS-buh/`, `artifacts/KAS-pulse/`
   добавлены в корневой `.gitignore`. Запрещено делать `git add -A` в корне
   ради проектных файлов и снимать это игнорирование.
3. Корневой репозиторий — только файлы уровня воркспейса: корневые конфиги
   (`pnpm-workspace.yaml`, `tsconfig*`, `package.json`, `.gitignore`), `lib/`,
   `scripts/`, `.agents/`, `downloads/` (APK игнорируются правилом `*.apk`).
4. Сессия проекта X НЕ редактирует и НЕ коммитит ничего в `artifacts/Y` (Y ≠ X)
   и не делает коммиты в корневой репозиторий, кроме правок уровня воркспейса,
   которые её задача явно требует.
5. Осознанно общее (не разделять без явной просьбы пользователя):
   pnpm-воркспейс (catalog-зависимости; изменения `pnpm-lock.yaml` коммитятся
   в КОРНЕВОЙ репозиторий отдельным коммитом) и папка `downloads/` для готовых APK.

## Сборка PWA для хостинга (Netlify)

Сайт KAS-aktive: https://regal-fenglisu-8fcd99.netlify.app/
(старый https://adorable-bavarois-d05117.netlify.app/ — сломанный деплой
v1.0.10 от 28.09.2026, НЕ использовать)

Правильный порядок (ВСЕГДА, без исключений):

1. `npm run build:hosting` внутри `artifacts/KAS-aktive`
   (= `vite build --mode pwa` + `scripts/make-hosting-zip.mjs`).
2. Скрипт сам копирует `build-pwa` → `build-for-hosting`, пакует zip через
   `tar.exe` (bsdtar, пути через прямой слэш), ВАЛИДИРУЕТ записи (никаких
   backslash) и кладёт результат в `downloads/kas-aktive-pwa-<version>.zip`.
3. Загрузка в Netlify: zip из `downloads/` или drag&drop папки
   `build-for-hosting`.
4. После деплоя проверить: `GET /assets/<js-файл-из-index.html>` должен
   отдавать `content-type: application/javascript`, а НЕ `text/html`.

СТРОГО ЗАПРЕЩЕНО: `Compress-Archive` и `[System.IO.Compression.ZipFile]`
для hosting-zip — они пишут пути записей с backslash (`assets\file.js`),
Netlify распаковывает их в плоские файлы с литеральным backslash в имени.
В итоге на сервере нет папки `assets/`, SPA-rewrite `_redirects` отдаёт
index.html вместо JS → белый экран сайта.
(Инцидент 28.09.2026: именно так был сломан деплой v1.0.10.)
Правило распространяется на hosting-zip ЛЮБОГО проекта воркспейса.
