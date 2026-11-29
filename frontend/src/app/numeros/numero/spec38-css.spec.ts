// Spec 38, CA38.15: o .css de cada componente tocado fica abaixo de 4 kB e as classes usadas são otz-*, pi e as do
// próprio componente. Lido do disco em tempo de execução (o vitest roda em Node), como spec21-janela.spec.ts.

async function ler(relativo: string): Promise<string> {
  const modFs = 'node:fs';
  const modPath = 'node:path';
  const fs = (await import(/* @vite-ignore */ modFs)) as {
    readFileSync(p: string, enc: string): string;
    existsSync(p: string): boolean;
  };
  const path = (await import(/* @vite-ignore */ modPath)) as { resolve(...p: string[]): string };
  const cwd = (globalThis as unknown as { process: { cwd(): string } }).process.cwd();
  const achado = [path.resolve(cwd, relativo), path.resolve(cwd, 'frontend', relativo)].find((c) => fs.existsSync(c));
  if (!achado) throw new Error(`${relativo} não encontrado a partir de ${cwd}`);
  return fs.readFileSync(achado, 'utf8');
}

const ARQUIVOS_CSS = [
  'src/app/layout/shell.css',
  'src/app/layout/shell-menu.css',
  'src/app/numeros/numeros.page.css',
  'src/app/numeros/novo-numero.dialog.css',
  'src/app/numeros/qr.dialog.css',
  'src/app/numeros/numero/numero.page.css',
  'src/app/numeros/numero/aba.css',
  'src/app/numeros/numero/aba-horario.css',
];

// Componente => (arquivos do template, prefixos das classes próprias)
const COMPONENTES: [string[], RegExp][] = [
  [['src/app/layout/shell.ts'], /^(otz-|pi$|pi-|shell__)/],
  [['src/app/numeros/numeros.page.ts'], /^(otz-|pi$|pi-|numeros__)/],
  [['src/app/numeros/novo-numero.dialog.ts'], /^(otz-|pi$|pi-|novo-numero)/],
  [['src/app/numeros/qr.dialog.ts'], /^(otz-|pi$|pi-|qr-dialog)/],
  [
    [
      'src/app/numeros/numero/numero.page.ts',
      'src/app/numeros/numero/aba-resumo.ts',
      'src/app/numeros/numero/aba-conexao.ts',
      'src/app/numeros/numero/aba-quem-responde.ts',
      'src/app/numeros/numero/aba-limites.ts',
      'src/app/numeros/numero/aba-horario.ts',
      'src/app/numeros/numero/aba-equipe.ts',
      'src/app/numeros/numero/aba-contatos.ts',
      'src/app/numeros/numero/aba-comandos.ts',
    ],
    // A aba Conexão é também o Meu WhatsApp do cliente (spec O, O3): as classes dele (cliente-alvo, wa-*) vêm junto
    /^(otz-|pi$|pi-|numero__|aba__|aba-|horario__|cliente-|wa-)/,
  ],
];

describe('CA38.15 tamanho dos .css', () => {
  for (const arquivo of ARQUIVOS_CSS) {
    it(`${arquivo} tem menos de 4 kB`, async () => {
      const css = await ler(arquivo);
      expect(new TextEncoder().encode(css).length).toBeLessThan(4096);
    });
  }
});

describe('CA38.15 só classes otz-*, pi e as do próprio componente', () => {
  for (const [arquivos, permitidas] of COMPONENTES) {
    for (const arquivo of arquivos) {
      it(`${arquivo}: as classes estáticas do template`, async () => {
        const fonte = await ler(arquivo);
        const template = fonte.slice(fonte.indexOf('template:'));
        const usadas = new Set<string>();
        for (const m of template.matchAll(/\sclass="([^"]*)"/g)) {
          if (m[1].includes('{{')) continue;
          for (const c of m[1].split(/\s+/).filter(Boolean)) usadas.add(c);
        }
        const fora = [...usadas].filter((c) => !permitidas.test(c));
        expect(fora, `classes fora do padrão em ${arquivo}`).toEqual([]);
      });
    }
  }

  for (const arquivo of ARQUIVOS_CSS) {
    it(`${arquivo}: seletores só com classes do padrão (sem hex, sem rgb, sem --otz-p-)`, async () => {
      const css = (await ler(arquivo)).replace(/\/\*[\s\S]*?\*\//g, '');
      expect(css).not.toMatch(/#[0-9a-f]{3,8}\b/i);
      expect(css).not.toMatch(/\brgba?\(|\bhsla?\(/i);
      expect(css).not.toMatch(/--otz-p-/);
      const classes = new Set([...css.matchAll(/\.([a-zA-Z_][\w-]*)/g)].map((m) => m[1]));
      // classes dos filhos que o componente não controla (do design system, de outros componentes) vêm com otz-
      const estranhas = [...classes].filter(
        (c) => !/^(otz-|pi$|pi-|shell__|shell-|numeros__|novo-numero|qr-dialog|numero__|aba__|aba-|horario__)/.test(c),
      );
      expect(estranhas, arquivo).toEqual([]);
    });
  }
});
