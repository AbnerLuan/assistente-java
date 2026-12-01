// Spec U5 U15: um termo por ideia. Varre os fontes das telas do cliente (e das telas da equipe que o
// cliente alcança pelo "Ver como") e confere que o vocabulário antigo não voltou. O detector olha só
// texto: comentário e identificador não contam. Cada exceção diz por que fica.

interface Fonte {
  nome: string;
  texto: string;
}

// Os termos que saíram. Cada regra é uma ideia da tabela do pedido.
const PROIBIDOS: { id: string; re: RegExp }[] = [
  { id: 'CAU5.15.1 modo Desligado', re: /\bDesligado\b|só registra/ },
  // Em minúscula, só a frase que o cliente lê ("modo desligado", "começa desligado"); o valor `desligado` da API é identificador
  { id: 'CAU5.15.1 frase com desligado', re: /\b(modo|fica|ficar|está|começa|nasce|número) desligad[oa]\b/i },
  { id: 'CAU5.15.2 colaborador', re: /colaborador/i },
  { id: 'CAU5.15.2 atendente', re: /\b(o|um|do|ao|pelo|por|de) atendentes?\b|Por atendente|Aguardando atendente/i },
  { id: 'CAU5.15.2 pessoa que responde', re: /pessoa da equipe|por uma pessoa|identificar a pessoa|resposta da pessoa|pede uma pessoa|Pessoa<\/th>/i },
  { id: 'CAU5.15.3 a empresa é a IA', re: /(à|a|da|do) empresa (decidiu|transfere|pede|recebe|faria|responderia)|sistema da empresa|endpoint da empresa|gateway da empresa|à empresa|pela empresa/ },
  { id: 'CAU5.15.4 nuvem', re: /IA na nuvem|fora da empresa|Padrão da instalação/ },
  { id: 'CAU5.15.5 ouvido', re: /Ouvido|é ouvido/ },
  { id: 'CAU5.15.6 instância', re: /atend-c\d/ },
  { id: 'CAU5.15.7 IANA', re: /IANA|America\/Sao_Paulo[^']/ },
  { id: 'CAU5.15.8 dólar', re: /US\$|formatarUsd/ },
  { id: 'CAU5.15.9 notas do glossário', re: /\(substitui/ },
];

// "arquivo" -> trechos de linha que ficam, com o motivo.
const EXCECOES: Record<string, { trecho: RegExp; motivo: string }[]> = {
  'cliente/rotulos-do-cliente.ts': [
    {
      trecho: /no sistema da empresa'?\s*:|falhas seguidas do sistema da empresa'?\s*:/,
      motivo: 'chave de leitura: é o texto que o servidor grava no motivo da passagem, não o que o cliente lê',
    },
  ],
  'atendimento/atendimento.service.ts': [
    {
      trecho: /humano: 'Colaborador',|humano: 'Um colaborador está cuidando/,
      motivo: 'estado da conversa nas telas da operação da equipe (/atendimento); o cliente lê rotulos-do-cliente.ts ("Com a equipe")',
    },
  ],
  'cliente/agenda/agenda.page.ts': [
    { trecho: /A agenda está desligada/, motivo: 'é a agenda desligada pela chave da própria agenda (spec AG3, DAG3.15), outra ideia: não é o modo da IA' },
  ],
  'cliente/agenda/agenda-no-inicio.ts': [
    { trecho: /A agenda está desligada/, motivo: 'é a agenda desligada pela chave da própria agenda (spec AG3, DAG3.13), outra ideia: não é o modo da IA' },
  ],
  'cliente/memoria-do-contato.ts': [
    { trecho: /A memória está desligada/, motivo: 'é a chave de memória do contato, outra ideia: não é o modo da IA' },
  ],
  'numeros/numero/aba-horario.ts': [
    { trecho: /America\/Sao_Paulo/, motivo: 'valor padrão do campo, não texto visível' },
  ],
  'cliente/configurar.page.ts': [
    { trecho: /America\/Sao_Paulo/, motivo: 'valor padrão do campo, não texto visível' },
  ],
};

// Fora do alcance: só sobram aqui as seções do catálogo de ajuda que o cliente nunca alcança.
const SECOES_DO_CATALOGO = { inicio: '// --- Números ---', fim: '// --- Custos (só existe no PESSOAL) ---' };
const SECOES_DO_CATALOGO_2 = { inicio: '// --- Atendimento: configuração do número ---', fim: '// --- Acesso ao painel (spec 13) ---' };

function soTexto(linha: string): string | null {
  const l = linha.trim();
  if (l.startsWith('//') || l.startsWith('*') || l.startsWith('/*') || l.startsWith('<!--')) return null;
  // comentário no fim da linha: '// ...' depois do código, fora de aspas simples
  return linha.replace(/\s\/\/\s.*$/, '').replace(/<!--.*?-->/g, '');
}

function violacoes(nome: string, texto: string): string[] {
  const achados: string[] = [];
  const excecoes = EXCECOES[nome] ?? [];
  texto.split('\n').forEach((linha, i) => {
    const t = soTexto(linha);
    if (t === null) return;
    if (excecoes.some((e) => e.trecho.test(t))) return;
    for (const p of PROIBIDOS) {
      if (p.re.test(t)) {
        achados.push(`${nome}:${i + 1} [${p.id}]: ${linha.trim().slice(0, 120)}`);
        break;
      }
    }
  });
  return achados;
}

function recorte(texto: string, inicio: string, fim: string): string {
  const a = texto.indexOf(inicio);
  const b = texto.indexOf(fim);
  if (a < 0 || b < 0 || b < a) throw new Error(`marcador não achado: ${inicio} / ${fim}`);
  return texto.slice(a, b);
}

async function fontes(): Promise<Fonte[]> {
  const modFs = 'node:fs';
  const modPath = 'node:path';
  const fs = (await import(/* @vite-ignore */ modFs)) as {
    readFileSync(p: string, enc: string): string;
    readdirSync(p: string, o: { withFileTypes: true }): { name: string; isDirectory(): boolean }[];
    existsSync(p: string): boolean;
  };
  const path = (await import(/* @vite-ignore */ modPath)) as { resolve(...p: string[]): string; join(...p: string[]): string };
  const cwd = (globalThis as unknown as { process: { cwd(): string } }).process.cwd();
  const raiz = [path.resolve(cwd, 'src/app'), path.resolve(cwd, 'frontend/src/app')].find((c) => fs.existsSync(c));
  if (!raiz) throw new Error(`src/app não encontrado a partir de ${cwd}`);
  const saida: Fonte[] = [];
  const andar = (dir: string): void => {
    for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
      const caminho = path.join(dir, e.name);
      if (e.isDirectory()) andar(caminho);
      else if (/\.ts$/.test(e.name) && !e.name.endsWith('.spec.ts'))
        saida.push({ nome: caminho.replace(/\\/g, '/').split('/src/app/')[1], texto: fs.readFileSync(caminho, 'utf8').replace(/\r\n/g, '\n') });
    }
  };
  andar(raiz);
  return saida;
}

// As telas do alcance: o painel do cliente, as abas do número (abertas no "Ver como") e os envios em massa.
// A Ajuda do cliente (ajuda.page.ts) fica de fora: o pedido a deixa como está.
const DO_ALCANCE = (nome: string): boolean =>
  (nome.startsWith('cliente/') && !nome.startsWith('cliente/ajuda.')) ||
  nome.startsWith('numeros/numero/') ||
  nome === 'numeros/qr.dialog.ts' ||
  nome.startsWith('atendimento/envios/') ||
  nome === 'atendimento/atendimento.service.ts';

describe('Spec U5 U15: vocabulário do cliente', () => {
  it('CAU5.15.10: os fontes das telas do alcance não têm os termos antigos', async () => {
    const todos = await fontes();
    const doAlcance = todos.filter((f) => DO_ALCANCE(f.nome));
    expect(doAlcance.length).toBeGreaterThan(40);
    const achados = doAlcance.flatMap((f) => violacoes(f.nome, f.texto));
    expect(achados).toEqual([]);
  });

  it('CAU5.15.10: as seções do catálogo de ajuda que o cliente alcança e o glossário não têm os termos antigos', async () => {
    const todos = await fontes();
    const catalogo = todos.find((f) => f.nome === 'shared/ajuda/textos.ts');
    expect(catalogo).toBeDefined();
    const texto = catalogo!.texto;
    // O catálogo guarda a ligação "docs: { ATENDIMENTO: 'Transferência para um atendente' }" com o título da seção do guia da equipe: não é texto da tela
    const semDocs = (t: string): string =>
      t
        .split('\n')
        .filter((l) => !l.includes('docs: {'))
        .join('\n');
    const trechos = [
      recorte(texto, SECOES_DO_CATALOGO.inicio, SECOES_DO_CATALOGO.fim),
      recorte(texto, SECOES_DO_CATALOGO_2.inicio, SECOES_DO_CATALOGO_2.fim),
      texto.slice(texto.indexOf('export const GLOSSARIO')),
    ];
    const achados = trechos.flatMap((t) => violacoes('shared/ajuda/textos.ts', semDocs(t)));
    expect(achados).toEqual([]);
  });

  it('o detector pega o termo antigo em template e em texto, e ignora comentário e identificador', () => {
    expect(violacoes('x.ts', '<h2>Passagem para o colaborador</h2>')).toHaveLength(1);
    expect(violacoes('x.ts', "const t = 'Desligado (só registra)';")).toHaveLength(1);
    expect(violacoes('x.ts', '<dt>Ouvido</dt>')).toHaveLength(1);
    expect(violacoes('x.ts', "texto: 'O número começa desligado.'")).toHaveLength(1);
    expect(violacoes('x.ts', "texto: 'Pessoa da equipe'")).toHaveLength(1);
    expect(violacoes('x.ts', "texto: 'O ATENDENTE responde'")).toHaveLength(1);
    expect(violacoes('x.ts', "rotulo: 'IA na nuvem',")).toHaveLength(1);
    expect(violacoes('x.ts', '<option value="">Padrão da instalação</option>')).toHaveLength(1);
    expect(violacoes('x.ts', 'return `US$ ${v}`;')).toHaveLength(1);
    expect(violacoes('x.ts', "['Conexão', 'Se está ligado (substitui \"Status\").']")).toHaveLength(1);
    expect(violacoes('x.ts', '<h2>Por atendente</h2>')).toHaveLength(1);
    expect(violacoes('x.ts', "texto: 'Nome do fuso (IANA).'")).toHaveLength(1);
    expect(violacoes('x.ts', '// o colaborador escreve (comentário)')).toEqual([]);
    expect(violacoes('x.ts', ' * Desligado, IA na nuvem')).toEqual([]);
    expect(violacoes('x.ts', '<!-- a empresa: sistema da empresa -->')).toEqual([]);
    expect(violacoes('x.ts', "this.servico.atendentes(); // atendente")).toEqual([]);
    expect(violacoes('x.ts', 'const a = servico.atendentes();')).toEqual([]);
    expect(violacoes('x.ts', "<p data-sem-atendentes>Ninguém da equipe respondeu.</p>")).toEqual([]);
    expect(violacoes('x.ts', "{ desligado: 'IA pausada' }")).toEqual([]);
  });

  it('a lista de exceções traz o motivo de cada trecho', () => {
    for (const [arquivo, lista] of Object.entries(EXCECOES)) {
      for (const e of lista) expect(e.motivo.length, arquivo).toBeGreaterThan(10);
    }
  });
});
