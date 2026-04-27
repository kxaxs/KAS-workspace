# KAS-Бухгалтерия

Очищенная версия проекта, экспортированного из Replit.

## Что внутри

- `artifacts/kas-buhgalteriya` — основное React/Vite-приложение.
- `artifacts/api-server` — Express API, доступен по `/api`.
- `lib/api-*` и `lib/db` — общие библиотеки, API-схемы и заготовка Drizzle/PostgreSQL.

## Что удалено при очистке

- история Git (`.git`) и Replit agent metadata;
- Replit-specific файлы (`.replit`, `.replitignore`, `replit.nix`, `.replit-artifact`);
- прототип `mockup-sandbox`;
- вложенный starter zip и скриншот из `attached_assets`;
- собранный backend `dist` и TypeScript build cache (`*.tsbuildinfo`);
- служебный пакет `scripts`, использовавшийся только Replit post-merge hook.

## Запуск

Требуется Node.js и pnpm. Если pnpm не установлен: `corepack enable && corepack prepare pnpm@latest --activate`.

```bash
pnpm install
pnpm run dev:web
```

По умолчанию фронтенд запускается на порту `5173`. Можно переопределить:

```bash
PORT=3000 BASE_PATH=/ pnpm run dev:web
```

API-сервер:

```bash
pnpm run dev:api
```

По умолчанию API слушает порт `3001`.

## Сборка и проверка

```bash
pnpm run typecheck
pnpm run build
```


> `pnpm-lock.yaml` удалён намеренно: исходный lockfile относился к Replit-прототипу и содержал удалённый `mockup-sandbox`. После `pnpm install` будет создан актуальный lockfile.
