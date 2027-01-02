// Spec T, CAT.11 e CAT.12 (D7): contraste WCAG dos pares principais de cada tema (>= 4,5:1 para texto; >= 3:1 para borda de controle e foco), foco visível e o formato dos arquivos de
// tema. Lê os CSS de src/styles (tema, tokens da marca e tokens otz), resolve var() e calcula a razão de contraste.
import { lerArquivo } from '../test/spec40';

type Tokens = Map<string, string>;

const TEMAS = ['deu-retorno', 'deu-retorno-escuro', 'otimiza'] as const;

function declaracoes(css: string): Tokens {
  const mapa: Tokens = new Map();
  const semComentarios = css.replace(/\/\*[\s\S]*?\*\//g, '');
  for (const m of semComentarios.matchAll(/(--[\w-]+)\s*:\s*([^;{}]+);/g))
    mapa.set(m[1], m[2].trim());
  return mapa;
}

// O bloco :root[data-tema='x'] { ... } de um arquivo de tema (vazio se não existe)
function blocoDoTema(css: string, tema: string): Tokens {
  const semComentarios = css.replace(/\/\*[\s\S]*?\*\//g, '');
  const m = new RegExp(`:root\\[data-tema='${tema}'\\]\\s*\\{([^}]*)\\}`).exec(semComentarios);
  return m ? declaracoes(`{${m[1]}}`) : new Map();
}

function resolver(nome: string, camadas: Tokens[], fundo = 0): string {
  if (fundo > 12) throw new Error(`ciclo em ${nome}`);
  let valor: string | undefined;
  for (const camada of camadas) {
    if (camada.has(nome)) {
      valor = camada.get(nome);
      break;
    }
  }
  if (valor === undefined) throw new Error(`token ${nome} sem valor`);
  const ref = /^var\((--[\w-]+)\)$/.exec(valor);
  return ref ? resolver(ref[1], camadas, fundo + 1) : valor;
}

function luminancia(hex: string): number {
  const h = hex.replace('#', '');
  const cheio = h.length === 3 ? [...h].map((c) => c + c).join('') : h;
  const canais = [0, 2, 4].map((i) => parseInt(cheio.slice(i, i + 2), 16) / 255);
  const [r, g, b] = canais.map((c) => (c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4));
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

export function contraste(a: string, b: string): number {
  const [x, y] = [luminancia(a), luminancia(b)];
  return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
}

let otz: Tokens;
let marca: Tokens;
const arquivos: Record<string, string> = {};

beforeAll(async () => {
  otz = declaracoes(await lerArquivo('src/styles/otz/tokens.css'));
  marca = declaracoes(await lerArquivo('src/styles/dr/tokens.css'));
  for (const t of TEMAS) arquivos[t] = await lerArquivo(`src/styles/temas/${t}.css`);
});

// Os tokens do tema: o que o arquivo remapeia vale, o resto é o otz (sem o atributo, ou em "otimiza")
function cor(tema: string, token: string): string {
  return resolver(token, [blocoDoTema(arquivos[tema], tema), marca, otz]);
}

// Os pares de texto do painel. [descrição, token do texto, token do fundo, mínimo]
const PARES: [string, string, string, number][] = [
  ['texto em fundo', '--otz-color-text-default', '--otz-color-bg-app', 4.5],
  ['texto em superfície', '--otz-color-text-default', '--otz-color-bg-surface', 4.5],
  ['texto em área sutil', '--otz-color-text-default', '--otz-color-bg-subtle', 4.5],
  ['texto no hover', '--otz-color-text-default', '--otz-color-bg-hover', 4.5],
  ['texto no item selecionado', '--otz-color-text-default', '--otz-color-bg-selected', 4.5],
  ['texto secundário em fundo', '--otz-color-text-secondary', '--otz-color-bg-app', 4.5],
  ['texto secundário em superfície', '--otz-color-text-secondary', '--otz-color-bg-surface', 4.5],
  ['texto sobre a ação', '--otz-color-text-on-primary', '--otz-color-action-primary-bg', 4.5],
  [
    'texto sobre a ação em hover',
    '--otz-color-text-on-primary',
    '--otz-color-action-primary-bg-hover',
    4.5,
  ],
  [
    'texto sobre a ação pressionada',
    '--otz-color-text-on-primary',
    '--otz-color-action-primary-bg-active',
    4.5,
  ],
  ['link em fundo', '--otz-color-text-link-strong', '--otz-color-bg-app', 4.5],
  ['link em superfície', '--otz-color-text-link', '--otz-color-bg-surface', 4.5],
  ['link no item selecionado', '--otz-color-text-link-strong', '--otz-color-bg-selected', 4.5],
  [
    'botão secundário em superfície',
    '--otz-color-action-secondary-text',
    '--otz-color-bg-surface',
    4.5,
  ],
  [
    'botão secundário em hover',
    '--otz-color-action-secondary-text-hover',
    '--otz-color-bg-selected',
    4.5,
  ],
  ['texto sobre o realce', '--otz-color-text-on-tint', '--otz-color-bg-tint', 4.5],
  ['erro em superfície', '--otz-color-text-danger', '--otz-color-bg-surface', 4.5],
  ['aviso de sucesso', '--otz-color-feedback-success-text', '--otz-color-feedback-success-bg', 4.5],
  ['aviso de erro', '--otz-color-feedback-error-text', '--otz-color-feedback-error-bg', 4.5],
  ['aviso de atenção', '--otz-color-feedback-warning-text', '--otz-color-feedback-warning-bg', 4.5],
  ['aviso de informação', '--otz-color-feedback-info-text', '--otz-color-feedback-info-bg', 4.5],
  [
    'etiqueta concluído',
    '--otz-color-status-concluido-text',
    '--otz-color-status-concluido-bg',
    4.5,
  ],
  ['etiqueta pendente', '--otz-color-status-pendente-text', '--otz-color-status-pendente-bg', 4.5],
  [
    'etiqueta em andamento',
    '--otz-color-status-andamento-text',
    '--otz-color-status-andamento-bg',
    4.5,
  ],
  ['etiqueta externo', '--otz-color-status-externo-text', '--otz-color-status-externo-bg', 4.5],
  ['etiqueta novo', '--otz-color-status-novo-text', '--otz-color-status-novo-bg', 4.5],
  // Componentes de interface (WCAG 1.4.11): 3:1
  ['borda de controle em superfície', '--otz-color-border-control', '--otz-color-bg-surface', 3],
  ['borda ativa em superfície', '--otz-color-border-active', '--otz-color-bg-surface', 3],
  ['anel de foco em fundo', '--otz-color-focus-ring', '--otz-color-bg-app', 3],
  ['anel de foco em superfície', '--otz-color-focus-ring', '--otz-color-bg-surface', 3],
  // Spec UXC2: o que está ligado no portal (filtro, período, visão) é a cor do texto com o texto na cor da superfície; o destrutivo fora do diálogo é texto de perigo no contorno
  ['ligado no portal', '--otz-color-bg-surface', '--otz-color-text-default', 4.5],
  ['destrutivo de contorno em hover', '--otz-color-feedback-error-text', '--otz-color-feedback-error-bg', 4.5],
];

describe('CAT.11: contraste WCAG dos pares principais de cada tema', () => {
  for (const tema of TEMAS) {
    describe(tema, () => {
      for (const [descricao, texto, fundo, minimo] of PARES) {
        it(`${descricao} (${texto} sobre ${fundo}) >= ${minimo}:1`, () => {
          const razao = contraste(cor(tema, texto), cor(tema, fundo));
          expect(
            razao,
            `${cor(tema, texto)} sobre ${cor(tema, fundo)} = ${razao.toFixed(2)}`,
          ).toBeGreaterThanOrEqual(minimo);
        });
      }
    });
  }

  it('o cálculo confere com valores conhecidos (preto sobre branco 21:1; petróleo sobre areia ~14:1)', () => {
    expect(contraste('#000000', '#ffffff')).toBeCloseTo(21, 5);
    expect(contraste('#0f2a30', '#faf6f0')).toBeGreaterThan(13.9);
  });

  it('as cores da marca no tema claro são as pedidas: fundo areia, superfície branca, texto petróleo, ação coral com texto petróleo, link coral-700', () => {
    expect(cor('deu-retorno', '--otz-color-bg-app')).toBe('#faf6f0');
    expect(cor('deu-retorno', '--otz-color-bg-surface')).toBe('#ffffff');
    expect(cor('deu-retorno', '--otz-color-text-default')).toBe('#0f2a30');
    expect(cor('deu-retorno', '--otz-color-action-primary-bg')).toBe('#ff5a36');
    expect(cor('deu-retorno', '--otz-color-text-on-primary')).toBe('#0f2a30');
    expect(cor('deu-retorno', '--otz-color-text-link')).toBe('#b4320f');
    expect(cor('deu-retorno', '--otz-color-border-subtle')).toBe('#e4dbcd');
    expect(cor('deu-retorno', '--otz-color-border-control')).toBe('#6f8082');
  });

  it('as cores da marca no tema escuro são as pedidas: fundo petróleo, superfície petróleo-800, texto areia, secundário apoio-escuro, ação coral com texto petróleo', () => {
    expect(cor('deu-retorno-escuro', '--otz-color-bg-app')).toBe('#0f2a30');
    expect(cor('deu-retorno-escuro', '--otz-color-bg-surface')).toBe('#173840');
    expect(cor('deu-retorno-escuro', '--otz-color-text-default')).toBe('#faf6f0');
    expect(cor('deu-retorno-escuro', '--otz-color-text-secondary')).toBe('#c9d4d4');
    expect(cor('deu-retorno-escuro', '--otz-color-action-primary-bg')).toBe('#ff5a36');
    expect(cor('deu-retorno-escuro', '--otz-color-text-on-primary')).toBe('#0f2a30');
  });

  it('nenhum tema usa branco sobre a ação coral', () => {
    for (const tema of ['deu-retorno', 'deu-retorno-escuro']) {
      expect(cor(tema, '--otz-color-text-on-primary')).not.toBe('#ffffff');
    }
  });

  it('foco visível em todos os temas: o contorno de foco do otz (largura, cor e afastamento) usa --otz-color-focus-ring, que cada tema remapeia, e nenhum tema o zera', async () => {
    const otzCss = await lerArquivo('src/styles/otz/otz.css');
    const foco = /\.otz-base :focus-visible[^{]*\{([^}]*)\}/.exec(otzCss)?.[1] ?? '';
    expect(foco).toContain('outline-width: var(--otz-focus-width)');
    expect(foco).toContain('outline-color: var(--otz-color-focus-ring)');
    expect(foco).toContain('outline-offset: var(--otz-focus-offset)');
    for (const tema of TEMAS) {
      expect(arquivos[tema], tema).not.toMatch(/outline\s*:\s*(none|0)/);
      expect(arquivos[tema], tema).not.toMatch(/--otz-focus-width\s*:\s*0/);
    }
  });
});

describe('D12: botão de perigo e botão desabilitado nos temas da marca (decisão do dono, 2026-11-28)', () => {
  // O otz usa o texto da ação principal sobre o perigo; os temas da marca usam texto branco (--otz-color-text-on-danger, aplicado em styles/temas/botoes.css)
  const textoDoPerigo = (tema: string) =>
    tema === 'otimiza' ? '--otz-color-text-on-primary' : '--otz-color-text-on-danger';

  for (const tema of TEMAS) {
    it(`${tema}: texto sobre o botão de perigo e sobre o perigo em hover >= 4,5:1`, () => {
      for (const fundo of ['--otz-color-action-danger-bg', '--otz-color-action-danger-bg-hover']) {
        const razao = contraste(cor(tema, textoDoPerigo(tema)), cor(tema, fundo));
        expect(razao, `${tema} ${fundo} = ${razao.toFixed(2)}`).toBeGreaterThanOrEqual(4.5);
      }
    });
  }

  it('nos temas da marca o perigo é vermelho fechado com texto branco', () => {
    for (const tema of ['deu-retorno', 'deu-retorno-escuro']) {
      expect(cor(tema, '--otz-color-action-danger-bg'), tema).toBe('#b42318');
      expect(cor(tema, '--otz-color-text-on-danger'), tema).toBe('#ffffff');
    }
  });

  it('nos temas da marca o desabilitado é cinza neutro, legível (>= 3:1) e diferente da ação coral', () => {
    for (const tema of ['deu-retorno', 'deu-retorno-escuro']) {
      const fundo = cor(tema, '--otz-color-action-disabled-bg');
      expect(fundo, tema).not.toBe(cor(tema, '--otz-color-action-primary-bg'));
      expect(
        contraste(cor(tema, '--otz-color-action-disabled-text'), fundo),
        tema,
      ).toBeGreaterThanOrEqual(3);
    }
  });

  it('styles/temas/botoes.css só aplica tokens e só nos temas da marca, importado depois dos temas', async () => {
    const css = (await lerArquivo('src/styles/temas/botoes.css')).replace(/\/\*[\s\S]*?\*\//g, '');
    const seletores = [...css.matchAll(/([^{}]+)\{/g)].flatMap((m) =>
      m[1].split(',').map((x) => x.trim()),
    );
    expect(seletores.length).toBeGreaterThan(0);
    for (const seletor of seletores)
      expect(seletor).toMatch(/^:root\[data-tema\^='deu-retorno'\] \.otz-botao/);
    for (const m of css.matchAll(/(?:color|border-color|background-color)\s*:\s*([^;]+);/g))
      expect(m[1].trim()).toMatch(/^var\(--otz-color-[\w-]+\)$/);
    const estilos = await lerArquivo('src/styles.css');
    expect(estilos.indexOf("./styles/temas/botoes.css' layer(otz)")).toBeGreaterThan(
      estilos.indexOf('./styles/temas/otimiza.css'),
    );
  });
});

describe('CAT.12: formato dos arquivos de tema', () => {
  it('otimiza não remapeia token algum: sem bloco de tema, o painel fica como o otz de hoje', () => {
    expect(blocoDoTema(arquivos['otimiza'], 'otimiza').size).toBe(0);
    expect(arquivos['otimiza']).not.toMatch(/:root/);
    for (const token of ['--otz-color-bg-app', '--otz-color-action-primary-bg']) {
      expect(cor('otimiza', token)).toBe(resolver(token, [otz]));
    }
  });

  it('os temas da marca só definem tokens --otz-color-*, --otz-shadow-* e color-scheme, nunca regras de componente', () => {
    for (const tema of ['deu-retorno', 'deu-retorno-escuro']) {
      const css = arquivos[tema].replace(/\/\*[\s\S]*?\*\//g, '');
      const bloco = blocoDoTema(arquivos[tema], tema);
      expect(bloco.size, tema).toBeGreaterThan(40);
      for (const nome of bloco.keys())
        expect(nome, `${tema}: ${nome}`).toMatch(/^--otz-(color|shadow)-/);
      // todo seletor é o :root do tema ou a prévia do seletor
      const seletores = [...css.matchAll(/([^{}]+)\{/g)].map((m) => m[1].trim());
      for (const seletor of seletores) {
        expect(seletor, `${tema}: ${seletor}`).toMatch(
          /^(:root\[data-tema='[\w-]+'\]|\[data-tema-previa='[\w-]+'\])$/,
        );
      }
      expect(css, tema).not.toMatch(/!important/);
    }
  });

  it('cada tema define a prévia do seletor (fundo, superfície, ação e texto)', () => {
    for (const tema of TEMAS) {
      const prévia = new RegExp(`\\[data-tema-previa='${tema}'\\]\\s*\\{([^}]*)\\}`).exec(
        arquivos[tema],
      );
      expect(prévia, tema).not.toBeNull();
      for (const nome of [
        '--previa-fundo',
        '--previa-superficie',
        '--previa-acao',
        '--previa-texto',
      ]) {
        expect(prévia![1], `${tema}: ${nome}`).toContain(nome);
      }
    }
  });

  it('a cópia do design system em src/styles/otz/ não ganhou o atributo data-tema (nunca é editada)', async () => {
    expect(await lerArquivo('src/styles/otz/tokens.css')).not.toContain('data-tema');
    expect(await lerArquivo('src/styles/otz/otz.css')).not.toContain('data-tema');
  });

  it('o styles.css importa os três temas depois dos tokens da marca, na mesma camada', async () => {
    const css = await lerArquivo('src/styles.css');
    const ordem = [
      './styles/otz/tokens.css',
      './styles/dr/tokens.css',
      ...TEMAS.map((t) => `./styles/temas/${t}.css`),
    ].map((arq) => css.indexOf(arq));
    expect(ordem.every((i) => i >= 0)).toBe(true);
    expect([...ordem].sort((a, b) => a - b)).toEqual(ordem);
    for (const t of TEMAS) expect(css).toMatch(new RegExp(`temas/${t}\\.css'\\s*layer\\(otz\\)`));
  });
});
