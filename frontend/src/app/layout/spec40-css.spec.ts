// Spec 40, CA40.11: o topo a 360 px cabe sem rolagem horizontal nos dois perfis, e o .css de cada componente
// alterado fica abaixo de 4 kB. O jsdom não mede layout: a rolagem horizontal é conferida pelas regras do CSS
// (quebra de linha, min-width: 0, nenhuma largura fixa acima de 360 px). Lido do disco.
import { lerArquivo, tamanhoDe } from '../test/spec40';

// Os .css que a spec 40 tocou (git diff main...HEAD) e os da casca que o topo usa.
const CSS_ALTERADOS = [
  'src/app/agentes/agente-editor.page.css',
  'src/app/auditoria/auditoria.page.css',
  'src/app/conversas/conversas-lista.page.css',
  'src/app/custos/custos.page.css',
  'src/app/docs/docs.page.css',
  'src/app/logs/logs.page.css',
  'src/app/shared/confirmacao/confirmacao.css',
  'src/app/layout/shell.css',
  'src/app/layout/shell-menu.css',
];

describe('CA40.11 .css abaixo de 4 kB', () => {
  for (const arq of CSS_ALTERADOS) {
    it(`${arq} < 4096 bytes`, async () => {
      expect(await tamanhoDe(arq)).toBeLessThan(4096);
    });
  }

  it('o CSS embutido da Ajuda (ajuda.ts) e do Apoio (apoio.ts) também é pequeno', async () => {
    for (const arq of ['src/app/shared/ajuda/ajuda.ts', 'src/app/shared/ajuda/apoio.ts']) {
      const codigo = await lerArquivo(arq);
      const estilos = /styles:\s*`([\s\S]*?)`/.exec(codigo)?.[1] ?? '';
      expect(estilos.length, arq).toBeLessThan(4096);
    }
  });
});

describe('CA40.11 sem largura fixa que force rolagem a 360 px', () => {
  // 360 px = 22,5 rem
  const LIMITE_REM = 22.5;

  for (const arq of CSS_ALTERADOS) {
    it(`${arq}: nenhum width/min-width fixo acima de 360 px fora de @media`, async () => {
      const css = await lerArquivo(arq);
      const base = css.replace(/@media[^{]*\{(?:[^{}]*\{[^{}]*\})*[^{}]*\}/g, '');
      const achados: string[] = [];
      for (const m of base.matchAll(/(^|[\s;{])(min-width|width)\s*:\s*([\d.]+)(px|rem)\s*[;}]/g)) {
        const valor = Number(m[3]);
        const rem = m[4] === 'px' ? valor / 16 : valor;
        if (rem > LIMITE_REM) achados.push(`${m[2]}: ${m[3]}${m[4]}`);
      }
      expect(achados, achados.join(', ')).toEqual([]);
    });
  }
});

describe('CA40.11 topo da casca', () => {
  it('o topo e o grupo de ações quebram linha e podem encolher (flex-wrap e min-width: 0)', async () => {
    const css = await lerArquivo('src/app/layout/shell.css');
    expect(css).toMatch(/\.otz-topbar\s*\{[^}]*flex-wrap:\s*wrap/);
    expect(css).toMatch(/\.shell__acoes\s*\{[^}]*flex-wrap:\s*wrap/);
    expect(css).toMatch(/\.shell__acoes\s*\{[^}]*min-width:\s*0/);
    expect(css).toMatch(/\.shell__grupo\s*\{[^}]*min-width:\s*0/);
    expect(css).toMatch(/\.shell__grupo\s*\{[^}]*max-width:\s*100%/);
  });

  it('o painel do menu Conta nunca passa da largura da janela', async () => {
    const css = await lerArquivo('src/app/layout/shell.css');
    const bloco = /\.shell__conta-painel\s*\{([^}]*)\}/.exec(css)![1];
    expect(bloco).toMatch(/max-width:\s*calc\(100vw/);
  });

  it('o aviso de status em erro quebra linha (não força largura)', async () => {
    const css = await lerArquivo('src/app/layout/shell.css');
    expect(css).toMatch(/\.shell__quebra\s*\{[^}]*white-space:\s*normal/);
  });

  it('os dois perfis usam o mesmo componente de topo: o PESSOAL tem tag curta e o ATENDIMENTO a tag de números', async () => {
    const shell = await lerArquivo('src/app/layout/shell.ts');
    expect(shell).toContain("open: 'WhatsApp ok'");
    expect(shell).toContain("close: 'WhatsApp fora'");
    expect(shell).toContain('rotuloNumeros()');
    // O texto longo "Status indisponível..." é a única mensagem comprida do topo e quebra linha
    expect(shell).toContain('shell__quebra');
  });
});
