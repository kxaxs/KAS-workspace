#!/usr/bin/env node
// Единая точка входа для живого превью любого Android/PWA-проекта воркспейса.
//
//   node scripts/pwa/phone-frame/preview.cjs KAS-timer
//   node scripts/pwa/phone-frame/preview.cjs KAS-timer --build    (сначала npm run build)
//   node scripts/pwa/phone-frame/preview.cjs --list
//
// Что делает:
//   1. читает порт проекта из projects.json (единый реестр);
//   2. проверяет, что порт не занят ЧУЖИМ проектом (SO_REUSEADDR на Windows);
//   3. при --build собирает веб-часть проекта;
//   4. поднимает `vite preview` на закреплённом порту, если он ещё не поднят;
//   5. проверяет <title> отданной страницы (статуса 200 недостаточно);
//   6. печатает ссылку на рамку: /open?project=<имя>.
const { spawn, spawnSync } = require('child_process');
const fs = require('fs');
const net = require('net');
const path = require('path');

// Корень воркспейса ищем сами: каталог, содержащий `artifacts`.
// Раньше здесь было жёсткое `../../..` от __dirname. Это верно, только если
// скрипт лежит в корне воркспейса; при копировании внутрь проекта (как в
// KAS-aktive) корнем становился сам проект, и путь из projects.json
// (`artifacts/<проект>`) удваивался. Поиск вверх работает в обоих случаях.
function findWorkspaceRoot(start) {
  let dir = path.resolve(start);
  for (let i = 0; i < 8; i++) {
    if (fs.existsSync(path.join(dir, 'artifacts'))) return dir;
    const parent = path.dirname(dir);
    if (parent === dir) break;
    dir = parent;
  }
  return path.resolve(start, '../../..');
}

const ROOT = findWorkspaceRoot(__dirname);
const REG = JSON.parse(fs.readFileSync(path.join(__dirname, 'projects.json'), 'utf8'));

function fail(msg) {
  console.error('ОШИБКА: ' + msg);
  process.exit(1);
}

function portOpen(port) {
  return new Promise((resolve) => {
    const s = net.connect({ port, host: '127.0.0.1' });
    s.setTimeout(700);
    s.once('connect', () => { s.destroy(); resolve(true); });
    s.once('timeout', () => { s.destroy(); resolve(false); });
    s.once('error', () => resolve(false));
  });
}

async function fetchTitle(url) {
  const res = await fetch(url, { redirect: 'follow' });
  if (!res.ok) return { ok: false, status: res.status };
  const html = await res.text();
  const m = html.match(/<title[^>]*>([\s\S]*?)<\/title>/i);
  return { ok: true, status: res.status, title: m ? m[1].trim() : null };
}

async function waitTitle(url, expect, tries = 40) {
  for (let i = 0; i < tries; i++) {
    try {
      const r = await fetchTitle(url);
      if (r.ok && r.title && r.title.includes(expect)) return r.title;
      if (r.ok && r.title) return { mismatch: r.title };
    } catch (e) { /* сервер ещё поднимается */ }
    await new Promise((r) => setTimeout(r, 500));
  }
  return null;
}

async function main() {
  const args = process.argv.slice(2);
  if (args.includes('--list') || args.length === 0) {
    console.log('Проекты в реестре:');
    for (const [name, p] of Object.entries(REG.projects)) {
      console.log(`  ${name.padEnd(14)} порт ${String(p.port).padEnd(6)} ${p.dir}`);
    }
    console.log('\nЗапуск: node scripts/pwa/phone-frame/preview.cjs <проект> [--build]');
    return;
  }

  const name = args.find((a) => !a.startsWith('--'));
  const doBuild = args.includes('--build');
  const p = REG.projects[name];
  if (!p) fail(`проект «${name}» не найден в projects.json. Известные: ${Object.keys(REG.projects).join(', ')}`);
  if (!p.build && !p.static) fail(`у проекта «${name}» нет веб-версии (только Android) — рамка не применима`);

  const projectDir = path.join(ROOT, p.dir);
  if (!fs.existsSync(projectDir)) fail(`каталог проекта не найден: ${projectDir}`);
  const buildDir = p.build ? path.join(projectDir, p.build) : projectDir;
  const url = `http://localhost:${p.port}/`;

  // 1. Порт уже занят?
  if (await portOpen(p.port)) {
    const t = await fetchTitle(url);
    if (t.ok && t.title && t.title.includes(p.title)) {
      console.log(`Порт ${p.port} уже обслуживает «${name}» (title: ${t.title}) — использую его.`);
      console.log(`\nРамка: http://localhost:${REG.framePort}/open?project=${encodeURIComponent(name)}`);
      return;
    }
    fail(
      `порт ${p.port} занят, но отдаёт чужое приложение (title: ${JSON.stringify(t)}).\n` +
        'Не убиваю чужой процесс (изоляция сессий). Освободи порт и повтори.'
    );
  }

  // 2. Сборка (по флагу) или проверка её наличия. Статические проекты не собираются.
  if (doBuild && !p.static) {
    console.log(`Сборка «${name}»…`);
    const isWin = process.platform === 'win32';
    const r = spawnSync(
      isWin ? process.env.ComSpec || 'cmd.exe' : 'npm',
      isWin ? ['/d', '/s', '/c', 'npm run build'] : ['run', 'build'],
      { cwd: projectDir, stdio: 'inherit', shell: false }
    );
    if (r.status !== 0) fail('сборка завершилась с ошибкой');
  } else if (p.static) {
    // Проекты без сборки отдают свой готовый HTML (обычно preview.html).
    const entry = p.entry || 'index.html';
    if (!fs.existsSync(path.join(projectDir, entry))) {
      fail(`нет входного файла: ${path.join(projectDir, entry)}. Укажи "entry" в projects.json.`);
    }
  } else if (!fs.existsSync(path.join(buildDir, 'index.html'))) {
    fail(`нет сборки: ${path.join(buildDir, 'index.html')}. Запусти с --build или собери проект вручную.`);
  }

  // 3. Поднимаем сервер превью на закреплённом порту:
  //    - проекты со сборкой — через локальный vite preview;
  // 	  - статические проекты (static: true) — через static-server.cjs.
  let child;
  if (p.static) {
    const staticSrv = path.join(__dirname, 'static-server.cjs');
    console.log(`Запуск статического сервера для «${name}» на порту ${p.port}…`);
    child = spawn(
      process.execPath,
      [staticSrv, projectDir, String(p.port), p.entry || 'index.html'],
      { cwd: projectDir, detached: true, stdio: 'ignore', shell: false }
    );
  } else {
    // Используем локальный vite проекта (npx не всегда есть в PATH фонового процесса).
    const viteBin = path.join(projectDir, 'node_modules', 'vite', 'bin', 'vite.js');
    if (!fs.existsSync(viteBin)) fail(`vite не установлен в ${projectDir} (нет node_modules/vite)`);
    console.log(`Запуск vite preview для «${name}» на порту ${p.port}…`);
    child = spawn(
      process.execPath,
      [viteBin, 'preview', '--port', String(p.port), '--strictPort', '--host', '127.0.0.1'],
      { cwd: projectDir, detached: true, stdio: 'ignore', shell: false }
    );
  }
  child.unref();

  // 4. Проверка идентичности по <title>.
  const title = await waitTitle(url, p.title);
  if (!title) fail(`сервер на ${url} не поднялся за 20 с`);
  if (typeof title === 'object') fail(`порт ${p.port} отдаёт чужой title ${JSON.stringify(title.mismatch)}, ожидался «${p.title}»`);

  console.log(`OK: ${url} → title «${title}»`);
  console.log(`\nРамка: http://localhost:${REG.framePort}/open?project=${encodeURIComponent(name)}`);
  console.log(`Сервер рамки (если не запущен): node scripts/pwa/phone-frame/frame-server.cjs`);
}

main().catch((e) => fail(e.message));