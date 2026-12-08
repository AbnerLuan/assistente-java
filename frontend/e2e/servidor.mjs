// Servidor estático do build do painel (../static) sob /admin/, com o retorno ao index.html para as rotas do app (SPA). Só para os testes de navegador.
import { createServer } from 'node:http';
import { existsSync, readFileSync, statSync } from 'node:fs';
import { extname, join, normalize, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const raiz = resolve(fileURLToPath(new URL('../../static', import.meta.url)));
const porta = Number(process.argv[2] ?? 4310);
const TIPOS = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.mjs': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.ico': 'image/x-icon',
  '.woff': 'font/woff',
  '.woff2': 'font/woff2',
};

if (!existsSync(join(raiz, 'index.html'))) {
  console.error(`Sem build em ${raiz}: rode "npx ng build" antes dos testes.`);
  process.exit(1);
}

createServer((req, res) => {
  const caminho = decodeURIComponent(new URL(req.url ?? '/', 'http://x').pathname);
  if (!caminho.startsWith('/admin/') && caminho !== '/admin') {
    res.writeHead(404).end('fora de /admin/');
    return;
  }
  const relativo = normalize(caminho.slice('/admin/'.length)).replace(/^([/\\]|\.\.)+/, '');
  let arquivo = join(raiz, relativo);
  const existe = existsSync(arquivo) && statSync(arquivo).isFile();
  if (!existe) {
    // Arquivo com extensão que não existe é 404; o resto é rota do app
    if (extname(relativo)) {
      res.writeHead(404).end('não encontrado');
      return;
    }
    arquivo = join(raiz, 'index.html');
  }
  res.writeHead(200, { 'content-type': TIPOS[extname(arquivo)] ?? 'application/octet-stream' });
  res.end(readFileSync(arquivo));
}).listen(porta, '127.0.0.1');
