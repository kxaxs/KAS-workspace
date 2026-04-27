# Отчёт об очистке

Исходный архив: `ReplitExport-kxaxs950993.tar.gz`.

## Удалено

- `.git/` — история Git и служебные объекты.
- `.agents/` — служебная директория Replit agent.
- `.replit`, `.replitignore`, `replit.nix`, `.replit-artifact/` — привязка к Replit.
- `attached_assets/` — вложенный starter zip и скриншот, не требуются для запуска приложения.
- `artifacts/mockup-sandbox/` — прототип/песочница, не часть основного приложения.
- `artifacts/api-server/dist/` и `lib/*/dist/` — собранные/generated файлы, пересоздаются командами build/typecheck.
- `*.tsbuildinfo` — кэш TypeScript.
- `scripts/` — пакет для Replit post-merge hook.

## Исправлено

- `artifacts/kas-buhgalteriya/package.json`: добавлены зависимости, которые реально импортируются UI-компонентами основного приложения.
- `artifacts/kas-buhgalteriya/vite.config.ts`: убраны Replit-плагины; добавлены локальные значения по умолчанию `PORT=5173` и `BASE_PATH=/`.
- `artifacts/api-server/src/index.ts`: добавлен порт по умолчанию `3001`.
- `package.json`: добавлены удобные команды `dev:web` и `dev:api`.
- `pnpm-workspace.yaml`: упрощён workspace и catalog под оставшиеся пакеты.

## Примечание

`pnpm-lock.yaml` удалён, потому что исходный lockfile относился к старому Replit workspace и содержал удалённый `mockup-sandbox`. После `pnpm install` pnpm создаст новый актуальный lockfile.
