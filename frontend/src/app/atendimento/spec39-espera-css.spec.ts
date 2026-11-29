// Spec 39: contas da espera (espera.ts, limiares da spec 37 D10), contagem de caracteres (D9, shared/aparar.ts) e
// CA39.12 (cada .css tocado abaixo de 4 kB; só classes otz-*, pi e as do próprio componente; nada que force largura
// fixa acima de 360 px). O jsdom não mede layout: a rolagem horizontal a 360, 768 e 1440 px é conferida pelas
// regras do CSS, pela tabela dentro de .otz-tabela-rolagem e pelo smoke visual da spec. Dados sintéticos.
import { caracteres as contarCaracteres } from '../shared/aparar';
import { minutosDeEspera, textoDeEspera, urgenciaDaEspera } from './espera';
import { lerArquivo } from '../test/spec39';

describe('espera.ts', () => {
  it('textoDeEspera nas bordas: 0, 1, 59, 60, 61, 1439, 1440, 1500, 2880 e 4320 minutos', () => {
    const casos: [number, string][] = [
      [0, 'menos de 1 min'],
      [1, '1 min'],
      [59, '59 min'],
      [60, '1 h'],
      [61, '1 h 1 min'],
      [1439, '23 h 59 min'],
      [1440, '1 dia'],
      [1500, '1 dia 1 h'],
      [2880, '2 dias'],
      [4320, '3 dias'],
    ];
    for (const [min, esperado] of casos) expect(textoDeEspera(min), String(min)).toBe(esperado);
  });

  it('urgenciaDaEspera: neutra abaixo do limiar, alerta até o dobro (inclusive), erro depois; null é neutra', () => {
    expect(urgenciaDaEspera(14, 15)).toBe('neutra');
    expect(urgenciaDaEspera(15, 15)).toBe('alerta');
    expect(urgenciaDaEspera(30, 15)).toBe('alerta');
    expect(urgenciaDaEspera(31, 15)).toBe('erro');
    expect(urgenciaDaEspera(null, 15)).toBe('neutra');
    expect(urgenciaDaEspera(0, 15)).toBe('neutra');
  });

  it('urgenciaDaEspera com limiar 0 (servidor mal configurado): não quebra e não dá NaN', () => {
    expect(['neutra', 'alerta', 'erro']).toContain(urgenciaDaEspera(5, 0));
  });

  it('minutosDeEspera: data inválida é null; futuro vira 0; trunca para minutos inteiros', () => {
    const agora = Date.parse('2026-10-16T14:30:00');
    expect(minutosDeEspera('lixo', agora)).toBeNull();
    expect(minutosDeEspera('', agora)).toBeNull();
    expect(minutosDeEspera('2026-10-16T14:35:00', agora)).toBe(0);
    expect(minutosDeEspera('2026-10-16T14:00:30', agora)).toBe(29);
    expect(minutosDeEspera('2026-10-16T14:00:00', agora)).toBe(30);
  });
});

describe('CA39.10 contarCaracteres: pontos de código, como len() do servidor', () => {
  it('conta emoji, ZWJ, bandeira, combinante, RTL, vazio e texto enorme', () => {
    expect(contarCaracteres('')).toBe(0);
    expect(contarCaracteres('abc')).toBe(3);
    expect(contarCaracteres('😀')).toBe(1);
    expect(contarCaracteres('👨‍👩‍👧')).toBe(5);
    expect(contarCaracteres('🇧🇷')).toBe(2);
    expect(contarCaracteres('é')).toBe(2);
    expect(contarCaracteres('ação')).toBe(4);
    expect(contarCaracteres('مرحبا')).toBe(5);
    expect(contarCaracteres('😀'.repeat(10000))).toBe(10000);
    expect(contarCaracteres('a'.repeat(1_000_000))).toBe(1_000_000);
  });

  it('um substituto solto (surrogate sem par) conta 1, não quebra (o servidor recusa o texto à parte)', () => {
    expect(contarCaracteres('\ud83d')).toBe(1);
    expect(contarCaracteres('a\ude00b')).toBe(3);
  });
});

const ARQUIVOS_CSS = [
  'src/app/atendimento/atendimento-lista.page.css',
  'src/app/atendimento/atendimento-lista-fila.css',
  'src/app/atendimento/atendimento-conversa.page.css',
  'src/app/atendimento/atendimento-conversa-abas.css',
  'src/app/atendimento/atendimento-conversa-compacta.css',
  'src/app/atendimento/aguardando.page.css',
  'src/app/atendimento/sombra.page.css',
  'src/app/atendimento/envios/envios.page.css',
];

describe('CA39.12 tamanho e disciplina dos .css', () => {
  for (const arquivo of ARQUIVOS_CSS) {
    it(`${arquivo} tem menos de 4 kB`, async () => {
      const css = await lerArquivo(arquivo);
      expect(new TextEncoder().encode(css).length).toBeLessThan(4096);
    });

    it(`${arquivo} não fixa largura em px acima de 360 (rolagem horizontal) nem usa !important`, async () => {
      const css = await lerArquivo(arquivo);
      const largos = [...css.matchAll(/(?:^|[;{\s])(?:min-)?width:\s*(\d+)px/g)].filter((m) => Number(m[1]) >= 360);
      expect(largos.map((m) => m[0].trim())).toEqual([]);
      expect(css).not.toMatch(/!important/);
    });
  }

  it('o .css de cada componente de página existe como referência no @Component (nenhum arquivo órfão)', async () => {
    const lista = await lerArquivo('src/app/atendimento/atendimento-lista.page.ts');
    const conversa = await lerArquivo('src/app/atendimento/atendimento-conversa.page.ts');
    expect(lista).toContain('atendimento-lista-fila.css');
    expect(conversa).toContain('atendimento-conversa-abas.css');
  });
});

const COMPONENTES: [string, RegExp][] = [
  ['src/app/atendimento/atendimento-lista.page.ts', /^(otz-|pi$|pi-|atendimento-lista__)/],
  ['src/app/atendimento/atendimento-conversa.page.ts', /^(otz-|pi$|pi-|atendimento-conversa__)/],
  ['src/app/atendimento/aguardando.page.ts', /^(otz-|pi$|pi-|aguardando__)/],
  ['src/app/atendimento/sombra.page.ts', /^(otz-|pi$|pi-|sombra__)/],
  ['src/app/atendimento/envios/envio-detalhe.page.ts', /^(otz-|pi$|pi-|envios__)/],
  ['src/app/atendimento/envios/envio-novo.page.ts', /^(otz-|pi$|pi-|envios__)/],
  ['src/app/atendimento/envios/envios-lista.page.ts', /^(otz-|pi$|pi-|envios__)/],
];

describe('CA39.12 só classes otz-*, pi e as do próprio componente', () => {
  for (const [arquivo, permitidas] of COMPONENTES) {
    it(`${arquivo}: as classes estáticas do template`, async () => {
      const fonte = await lerArquivo(arquivo);
      const classes = new Set<string>();
      for (const m of fonte.matchAll(/\sclass="([^"]*)"/g)) {
        for (const c of m[1].split(/\s+/)) if (c && !c.includes('{{')) classes.add(c);
      }
      for (const m of fonte.matchAll(/\[class\.([\w-]+)\]/g)) classes.add(m[1]);
      expect([...classes].filter((c) => !permitidas.test(c))).toEqual([]);
    });

    it(`${arquivo}: toda classe do próprio componente usada no template existe no .css`, async () => {
      const fonte = await lerArquivo(arquivo);
      const prefixo = permitidas.source.match(/([a-z-]+__)\)$/)?.[1];
      if (!prefixo) return;
      const css = (
        await Promise.all(
          ARQUIVOS_CSS.filter((a) => fonte.includes(a.split('/').pop()!)).map((a) => lerArquivo(a)),
        )
      ).join('\n');
      const usadas = new Set<string>();
      for (const m of fonte.matchAll(/\sclass="([^"]*)"/g)) {
        for (const c of m[1].split(/\s+/)) if (c.startsWith(prefixo)) usadas.add(c);
      }
      const semRegra = [...usadas].filter((c) => !css.includes('.' + c));
      // classes de gancho de teste/semântica sem regra própria são aceitas se também aparecem em outro seletor
      expect(semRegra, 'classes do componente sem nenhuma regra no .css').toEqual([]);
    });
  }

  it('as tabelas das telas tocadas ficam dentro de .otz-tabela-rolagem (sem rolagem horizontal da página)', async () => {
    for (const [arquivo] of COMPONENTES) {
      const fonte = await lerArquivo(arquivo);
      const tabelas = (fonte.match(/<table\b/g) ?? []).length;
      const envoltas = (fonte.match(/otz-tabela-rolagem/g) ?? []).length;
      expect(envoltas, arquivo).toBeGreaterThanOrEqual(tabelas);
    }
  });
});
