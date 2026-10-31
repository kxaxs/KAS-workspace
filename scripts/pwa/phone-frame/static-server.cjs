// Статический сервер для проектов без веб-сборки (чистый HTML/CSS/JS),
// например KAS-pulse, Kas-определитель, tower-defense.
// Поднимается preview.cjs, вручную запускать не нужно.
// Запуск: node static-server.cjs <dir> <port> [entry]
//   entry — файл, который отдаётся на «/» (по умолчанию index.html;
//           проекты без сборки отдают свой preview.html).
const http = require('http');
const fs = require('fs');
const path = require('path');

const ROOT = path.resolve(process.argv[2]);
const PORT = Number(process.argv[3]);
const ENTRY = (process.argv[4] || 'index.html').replace(/^\/+/, '');

if (!ROOT || !PORT) {
  console.error('usage: node static-server.cjs <dir> <port> [entry]');
  process.exit(1);
}

const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.svg': 'image/svg+xml',
  '.ico': 'image/x-icon',
  '.webmanifest': 'application/manifest+json',
  '.woff2': 'font/woff2',
};

http
  .createServer((req, res) => {
    let p = decodeURIComponent(req.url.split('?')[0]);
    if (p === '/') p = '/' + ENTRY;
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
      res.writeHead(200, {
        'Content-Type': MIME[path.extname(file).toLowerCase()] || 'application/octet-stream',
        'Cache-Control': 'no-store',
      });
      res.end(data);
    });
  })
  .listen(PORT, '127.0.0.1', () => {
    console.log(`static server: http://localhost:${PORT} -> ${ROOT}`);
  });
