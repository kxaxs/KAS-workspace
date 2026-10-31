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

// Корень воркспейса: каталог, содержащий `artifacts`. Нужен, чтобы проверять,
// существует ли проект на диске (в реестре могут остаться записи об удалённых).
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
const WS_ROOT = findWorkspaceRoot(__dirname);

// Проект считается доступным, если его каталог и точка входа реально есть на диске.
function projectAvailable(p) {
  if (!p || !p.dir) return false;
  const dir = path.join(WS_ROOT, p.dir);
  if (!fs.existsSync(dir)) return false;
  if (p.build) return fs.existsSync(path.join(dir, p.build, 'index.html'));
  return fs.existsSync(path.join(dir, p.entry || 'index.html'));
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
  const host = reg.wslHost || 'localhost';
  return 'http://' + host + ':' + p.port + '/';
}

http
  .createServer((req, res) => {
    const [rawPath, rawQuery] = req.url.split('?');
    let p = decodeURIComponent(rawPath || '/');
    const query = new URLSearchParams(rawQuery || '');

    // Реестр проектов — чтобы сессия могла сверить порт, не читая файл.
    // Поле available показывает, есть ли у проекта реальная веб-точка входа.
    if (p === '/projects.json') {
      const reg = readProjects();
      const out = { framePort: reg.framePort, wslHost: reg.wslHost, projects: {} };
      for (const [name, pr] of Object.entries(reg.projects || {})) {
        out.projects[name] = Object.assign({}, pr, { available: projectAvailable(pr) });
      }
      const body = JSON.stringify(out, null, 2);
      res.writeHead(200, { 'Content-Type': MIME['.json'], 'Cache-Control': 'no-store' });
      res.end(body);
      return;
    }

    // /open?project=NAME — единственная «умная» ссылка: сама подставляет app=.
    if (p === '/open') {
      const reg = readProjects();
      const name = query.get('project');
      const entry = reg.projects && reg.projects[name];
      if (entry && !projectAvailable(entry)) {
        res.writeHead(409, { 'Content-Type': MIME['.html'] });
        res.end(
          '<h1>409: проект недоступен</h1><p>«' +
            name +
            '» есть в projects.json, но его каталог или точка входа не найдены. ' +
            'Проверь поле «dir» (путь от корня воркспейса) и наличие сборки.</p>'
        );
        return;
      }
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