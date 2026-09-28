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
