// Общий сервер телефонного превью для ЛЮБОГО Android/PWA-проекта воркспейса.
// Запуск:  node scripts/pwa/phone-frame/frame-server.cjs   (порт 4180 или $PORT)
//
// Основная ссылка (рекомендуется) — по имени проекта из projects.json:
//   http://localhost:4180/open?project=KAS-timer      → 302 на рамку с нужным app=
// Прямая ссылка:
//   http://localhost:4180/phone-frame.html?app=<url-приложения>
// Служебное:
//   http://localhost:4180/projects.json               → реестр портов/каталогов
const http = require('http');
const fs = require('fs');
const path = require('path');

const ROOT = __dirname;
const PORT = Number(process.env.PORT || 4180);
const PROJECTS_FILE = path.join(ROOT, 'projects.json');

function readProjects() {
  try {
    return JSON.parse(fs.readFileSync(PROJECTS_FILE, 'utf8'));
  } catch (e) {
    return { framePort: PORT, projects: {} };
  }
}

const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.svg': 'image/svg+xml',
  '.css': 'text/css; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.ico': 'image/x-icon',
  '.webmanifest': 'application/manifest+json',
};

function projectUrl(name, reg) {
  const p = reg.projects && reg.projects[name];
  if (!p) return null;
  return 'http://localhost:' + p.port + '/';
}

http
  .createServer((req, res) => {
    const [rawPath, rawQuery] = req.url.split('?');
    let p = decodeURIComponent(rawPath || '/');
    const query = new URLSearchParams(rawQuery || '');

    // Реестр проектов — чтобы сессия могла сверить порт, не читая файл.
    if (p === '/projects.json') {
      const body = JSON.stringify(readProjects(), null, 2);
      res.writeHead(200, { 'Content-Type': MIME['.json'], 'Cache-Control': 'no-store' });
      res.end(body);
      return;
    }

    // /open?project=NAME — единственная «умная» ссылка: сама подставляет app=.
    if (p === '/open') {
      const reg = readProjects();
      const name = query.get('project');
      const target = name ? projectUrl(name, reg) : null;
      if (!target) {
        const known = Object.keys(reg.projects || {});
        res.writeHead(404, { 'Content-Type': MIME['.html'] });
        res.end(
          '<h1>404: неизвестный проект</h1><p>Укажи ?project= и одно из значений: ' +
            known.join(', ') +
            '</p>'
        );
        return;
      }
      const url = '/phone-frame.html?app=' + encodeURIComponent(target);
      res.writeHead(302, { Location: url, 'Cache-Control': 'no-store' });
      res.end();
      return;
    }

    if (p === '/') p = '/phone-frame.html';
    const file = path.join(ROOT, path.normalize(p).replace(/^([.][.][/\\])+/, ''));
    if (!file.startsWith(ROOT)) {
      res.writeHead(403);
      res.end('forbidden');
      return;
    }
    fs.readFile(file, (err, data) => {
      if (err) {
        res.writeHead(404);
        res.end('not found');
        return;
      }
      const ext = path.extname(file).toLowerCase();
      res.writeHead(200, {
        'Content-Type': MIME[ext] || 'application/octet-stream',
        'Cache-Control': 'no-store',
      });
      res.end(data);
    });
  })
  .listen(PORT, () => {
    const reg = readProjects();
    const names = Object.keys(reg.projects || {});
    console.log('phone-frame server on http://localhost:' + PORT);
    console.log('  /open?project=<' + names.join('|') + '>');
  });