# PWA: стандарт сборки и упаковки для ВСЕХ проектов воркспейса

Единый комплект инструментов лежит здесь (`scripts/pwa/`) и используется
любым проектом (KAS-buh, KAS-aktive, KAS-pulse, будущие). Не копировать
скрипты в проекты — вызывать отсюда, чтобы фиксы упаковки доставались всем сразу.

## Инструменты
| Файл | Назначение |
|---|---|
| `pack-pwa.ps1` | Упаковка `build/` в `downloads\<проект>-pwa-<версия>.zip`. Имена записей — с прямыми слэшами + самопроверка на бэкслеши. **Единственный допустимый способ паковать.** |
| `gen-pwa-icons.ps1` | Иконки PWA в `public/` из лаунчер-иконки Android (192/512/maskable/apple-180), фон берётся из угла иконки. |
| `smoke-pwa.cjs` | Проверка живого сайта/preview: манифест (≥2 иконки, maskable), SW active+controller, ассеты 200, офлайн-перезагрузка рендерит. |
| `check-zip-pwa.cjs` | Эмуляция деплоя: статика из распакованного zip (порт 4174) + puppeteer-рендер. |
| `README-PWA.template.txt` | Пользовательский README внутрь zip (`{NAME}`, `{VERSION}` подставляются сами). |

> Файлы `.ps1` в этой папке сохранены как **UTF-8 с BOM**. PowerShell 5.1 читает
> .ps1 без BOM как ANSI: кириллица в строках ломается и скрипт падает
> «синтаксической» ошибкой. После правок внешним редактором возвращайте BOM:
> `[IO.File]::WriteAllText($p, [IO.File]::ReadAllText($p, [Text.Encoding]::UTF8), (New-Object Text.UTF8Encoding $true))`.

## Цепочка релиза (по умолчанию)
1. `npm run build` — vite-plugin-pwa генерирует manifest.webmanifest, sw.js,
   workbox-*.js. В workbox-конфиге обязательны `skipWaiting: true` и
   `clientsClaim: true` (без clientsClaim SW активен, но не перехватывает
   открытую страницу — «SW есть, а офлайн не работает»).
2. `npx vite preview --port 4173 --strictPort` (фон) →
   `node <root>\scripts\pwa\smoke-pwa.cjs`.
3. `powershell -File <root>\scripts\pwa\pack-pwa.ps1 -ProjectDir <проект>`
   (в подключённых проектах: `npm run pwa:pack`).
4. Эмуляция деплоя: распаковать zip → `node <root>\scripts\pwa\check-zip-pwa.cjs <папка>`.
5. Деплой на хостинг с HTTPS **в корень домена** (Netlify Drop и т.п.).
6. Пост-проверка боевого сайта тем же `smoke-pwa.cjs <url>`.

## Подключение проекта (существующего или нового)
1. Зависимость: `npm i -D vite-plugin-pwa`.
2. `vite.config.ts`: плагин `VitePWA({ registerType: 'autoUpdate', injectRegister: false, manifest: {...}, workbox: { globPatterns: ['**/*.{js,css,html,ico,png,svg,woff2}'], navigateFallback: '/index.html', skipWaiting: true, clientsClaim: true } })`.
   Манифест: name/short_name/lang ru/display standalone/theme+background из
   палитры приложения; иконки pwa-192x192.png, pwa-512x512.png,
   pwa-maskable-512x512.png (purpose: maskable).
3. Точка входа: регистрация SW только в браузере:
   `if (!Capacitor.isNativePlatform() && 'serviceWorker' in navigator) import('virtual:pwa-register').then(({ registerSW }) => registerSW({ immediate: true }));`
   Внутри APK SW НЕ регистрировать (WebView кеширует старые ассеты и ломает
   обновления приложения) — guard не убирать.
4. Иконки: `powershell -File <root>\scripts\pwa\gen-pwa-icons.ps1 -ProjectDir <проект>`.
5. npm-скрипты проекта (как в KAS-buh):
   `"pwa:pack": "powershell -ExecutionPolicy Bypass -File ..\..\scripts\pwa\pack-pwa.ps1 -ProjectDir ."`,
   `"pwa:check": "node ..\..\scripts\pwa\smoke-pwa.cjs"`.
6. В `index.html`: `<link rel="icon" ... pwa-192x192.png>`,
   `<link rel="apple-touch-icon" ... apple-touch-icon-180x180.png>`,
   корректный `<title>` (его показывают мессенджеры рядом со ссылкой!).

## Белый экран: чек-лист причин (первое, что проверять)
1. `/assets/*` → 404 при живом index.html = zip упакован с бэкслешами
   (Compress-Archive!) или деплой не в корень. Лечится `pack-pwa.ps1` + редеплой.
2. index.html открыт файлом (file://) — module-скрипты вне сервера не живут.
3. HTTP без HTTPS — SW не встанет (само приложение рендерит, но «не PWA»).
4. Старый SW/кеш — Ctrl+Shift+R; крайний случай DevTools → Application →
   Service Workers → Unregister.
5. Опечатки в `<title>`/manifest — не белый экран, но позор в превью ссылок
   (Telegram кеширует старое превью: слать ссылку с `?v=2`).

## Версии и APK
- Версия в трёх местах: `APP_VERSION` (src/lib/app-core.ts),
  versionCode/versionName (android/app/build.gradle), version (package.json);
  имя zip берётся из package.json + имени папки проекта.
- APK после веб-правок: `npx cap sync android` → `gradlew.bat assembleRelease`
  → `apksigner verify` → копия в `downloads\`.

## Статус проектов
- KAS-buh: подключён полностью (эталон), npm-скрипты pwa:pack/pwa:check.
- KAS-aktive, KAS-pulse: репозитории не тронуты (параллельная работа);
  при потребности в PWA подключаются по разделу выше без правок общих скриптов.
