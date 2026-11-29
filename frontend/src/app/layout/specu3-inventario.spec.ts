// Spec U3, CAU3.4: o inventário (docs/reestruturacao/inventario-rotas.md) lista toda rota de app.routes.ts; rota sem item de menu tem o motivo escrito.
import { Route } from '@angular/router';
import { routes } from '../app.routes';
import { lerArquivo } from '../test/spec40';

// Caminho completo de cada rota (filhas incluídas), com "/" na frente; uma filha vazia vale o caminho do pai
function caminhos(rs: Route[], prefixo = ''): string[] {
  return rs.flatMap((r) => {
    const aqui = [prefixo, r.path ?? ''].filter(Boolean).join('/');
    return [`/${aqui}`, ...caminhos(r.children ?? [], aqui)];
  });
}

describe('CAU3.4 inventário das rotas', () => {
  it('toda rota de app.routes.ts está na tabela do inventário', async () => {
    const doc = await lerArquivo('../docs/reestruturacao/inventario-rotas.md');
    const linhas = doc.split('\n').filter((l) => l.startsWith('| `'));
    const documentadas = new Set(linhas.map((l) => /^\| `([^`]+)`/.exec(l)![1]));
    const doApp = new Set(caminhos(routes).filter((c) => c !== '/'));
    doApp.add('/');
    const faltando = [...doApp].filter((c) => !documentadas.has(c));
    expect(faltando, 'rotas de app.routes.ts sem linha em docs/reestruturacao/inventario-rotas.md').toEqual([]);
    const sobrando = [...documentadas].filter((c) => !doApp.has(c));
    expect(sobrando, 'linhas do inventário de rotas que não existem mais em app.routes.ts').toEqual([]);
  });

  it('toda linha sem item de menu ("nenhum") tem o motivo escrito', async () => {
    const doc = await lerArquivo('../docs/reestruturacao/inventario-rotas.md');
    for (const linha of doc.split('\n').filter((l) => l.startsWith('| `'))) {
      const celulas = linha.split('|').map((c) => c.trim());
      const [, rota, menu, , , motivo] = celulas;
      if (menu.startsWith('nenhum')) {
        expect(motivo.length, `${rota}: rota sem item de menu e sem motivo`).toBeGreaterThan(8);
        expect(motivo, `${rota}`).not.toBe('—');
      }
    }
  });
});
